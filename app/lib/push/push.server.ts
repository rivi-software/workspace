/**
 * Push notifications to the workspace's apps (docs/PUSH.md), off unless `PUSH_RELAY_URL` names a push relay. A
 * signed-in app registers its device with the relay, which answers a Web Push endpoint, and hands that endpoint and
 * keys of its own to the workspace (`subscribe`, `POST /api/v1/push/subscriptions`). When mail reaches the person's
 * inbox, the workspace encrypts a short notice for each of their subscriptions and posts it to the relay, which hands
 * it to Apple or Google unopened (`notifyNewMail`). A subscription is its session's, so whatever ends the session ends
 * its notifications, and one the relay calls gone is forgotten.
 */
import { and, eq, or } from "drizzle-orm";

import type { Database } from "~/db";
import {
  messages,
  pushSubscriptions,
  threads,
  workspaceSettings,
} from "~/db/schema";
import type { User } from "~/db/schema";
import { base64UrlDecode } from "~/lib/crypto";
import { errorMessage, parseJsonObject, stringOrNull } from "~/lib/guards";
import { newId } from "~/lib/ids";
import { threadHref } from "~/lib/mail/links";
import { ownAddresses } from "~/lib/mail/threads.server";
import { openSecret, sealSecret } from "~/lib/secret-box.server";

import { generateVapidKey, importVapidKey, sendPush } from "./web-push.server";
import type { PushOutcome, VapidKey } from "./web-push.server";

/** A request to subscribe the workspace cannot take, in words for the app's developer. */
export class PushError extends Error {
  override name = "PushError";
}

/** The relay's origin, or null while push is off: `PUSH_RELAY_URL` empty, or no HTTPS address. */
export const pushRelayOrigin = (env: Env): string | null => {
  // `wrangler types` types the var from wrangler.jsonc as the literal "" it holds there; a deployment sets any address.
  const address: string = env.PUSH_RELAY_URL;
  const configured = address.trim();

  if (!configured) {
    return null;
  }

  try {
    const url = new URL(configured);

    return url.protocol === "https:" ? url.origin : null;
  } catch {
    return null;
  }
};

export const pushEnabled = (env: Env): boolean => pushRelayOrigin(env) !== null;

/** Where an endpoint the relay gives out lives (relay/README.md): any other address is refused. */
const RELAY_PUSH_PATH = "/v1/push/";

/** The longest endpoint kept: the relay seals a device token of up to 4,096 characters (FCM's bound) into it. */
const MAX_ENDPOINT_LENGTH = 8192;

const VAPID_SETTING = "push.vapid-key";
const VAPID_PURPOSE = "push-vapid-key";

/** The key as `workspace_settings` keeps it: the public half as it is, the private half sealed. */
const readVapidRow = async (
  db: Database,
  env: Env
): Promise<VapidKey | null> => {
  const row = await db.query.workspaceSettings.findFirst({
    where: eq(workspaceSettings.key, VAPID_SETTING),
  });

  if (!row) {
    return null;
  }

  const stored = parseJsonObject(row.value);
  const publicKey = stringOrNull(stored.publicKey);

  const opened = await openSecret(
    env,
    VAPID_PURPOSE,
    stringOrNull(stored.privateJwk)
  );

  if (!publicKey || !opened) {
    return null;
  }

  try {
    // SAFETY: the sealed text is the JWK `vapidKey` wrote below; a broken one fails the import and counts as none.
    return await importVapidKey(JSON.parse(opened) as JsonWebKey, publicKey);
  } catch {
    return null;
  }
};

/**
 * The workspace's VAPID key, made on first use. A key whose private half no longer opens (`SESSION_SECRET` rotated)
 * is replaced, and every subscription with it: the relay bound each to the old key and would refuse the new one's
 * pushes, so the apps subscribe again when `GET /push` names another key.
 */
export const vapidKey = async (db: Database, env: Env): Promise<VapidKey> => {
  const existing = await readVapidRow(db, env);

  if (existing) {
    return existing;
  }

  const made = await generateVapidKey();

  const value = JSON.stringify({
    publicKey: made.publicKey,
    privateJwk: await sealSecret(
      env,
      VAPID_PURPOSE,
      JSON.stringify(made.privateJwk)
    ),
  });

  const stale = await db.query.workspaceSettings.findFirst({
    where: eq(workspaceSettings.key, VAPID_SETTING),
  });

  if (stale) {
    await db.delete(pushSubscriptions);
    await db
      .update(workspaceSettings)
      .set({ value, updatedAt: new Date().toISOString() })
      .where(
        and(
          eq(workspaceSettings.key, VAPID_SETTING),
          eq(workspaceSettings.value, stale.value)
        )
      );
  } else {
    // Two isolates may make the first key at once: one row is kept, and both read it back.
    await db
      .insert(workspaceSettings)
      .values({ key: VAPID_SETTING, value })
      .onConflictDoNothing();
  }

  const kept = await readVapidRow(db, env);

  return kept ?? importVapidKey(made.privateJwk, made.publicKey);
};

/** What an app reads before it subscribes (`GET /api/v1/push`): whether push is on, where to register, and the key. */
export const pushSettings = async (db: Database, env: Env) => {
  const relay = pushRelayOrigin(env);

  if (!relay) {
    return { enabled: false as const, relay: null, applicationServerKey: null };
  }

  const { publicKey } = await vapidKey(db, env);

  return { enabled: true as const, relay, applicationServerKey: publicKey };
};

/** A subscription as an app sends it: the shape of a browser's `PushSubscription.toJSON()`. */
export interface SubscriptionInput {
  endpoint: string;
  p256dh: string;
  auth: string;
}

/** A base64url value's `bytes` bytes, or null when it is no base64url or another length. */
const bytesOf = (
  value: string,
  bytes: number
): Uint8Array<ArrayBuffer> | null => {
  if (!/^[\w-]+={0,2}$/u.test(value)) {
    return null;
  }

  try {
    const decoded = base64UrlDecode(value);

    return decoded.length === bytes ? decoded : null;
  } catch {
    // Characters of base64url in a length base64 cannot have.
    return null;
  }
};

/**
 * Whether `value` is a P-256 public key as an app sends it: an uncompressed point on the curve. A point off the
 * curve would be kept and then fail every push, so the import that encrypts for it is tried here.
 */
const publicKeyOf = async (value: string): Promise<boolean> => {
  const raw = bytesOf(value, 65);

  if (raw?.[0] !== 4) {
    return false;
  }

  try {
    await crypto.subtle.importKey(
      "raw",
      raw,
      { name: "ECDH", namedCurve: "P-256" },
      false,
      []
    );

    return true;
  } catch {
    return false;
  }
};

/**
 * Keep where the session's app takes its notifications, in place of any it had: one subscription a session, and an
 * endpoint another session of the person held (the app signed in again) moves to this one.
 */
export const subscribe = async (
  db: Database,
  env: Env,
  user: User,
  sessionId: string,
  input: SubscriptionInput
): Promise<{ id: string }> => {
  const relay = pushRelayOrigin(env);

  if (!relay) {
    throw new PushError("Push notifications are off on this workspace.");
  }

  if (
    input.endpoint.length > MAX_ENDPOINT_LENGTH ||
    !input.endpoint.startsWith(`${relay}${RELAY_PUSH_PATH}`)
  ) {
    throw new PushError(`The endpoint is not one ${relay} gave out.`);
  }

  if (!(await publicKeyOf(input.p256dh)) || !bytesOf(input.auth, 16)) {
    throw new PushError(
      "The keys are a P-256 public key (65 bytes) and a 16-byte auth secret, base64url."
    );
  }

  // An endpoint is not its person's alone to know (it passes through the app and the relay), so one a colleague
  // holds stays theirs: taking it over would end their notices and send their phone what it cannot open.
  const holder = await db.query.pushSubscriptions.findFirst({
    columns: { userId: true },
    where: eq(pushSubscriptions.endpoint, input.endpoint),
  });

  if (holder && holder.userId !== user.id) {
    throw new PushError("The endpoint is another person's subscription.");
  }

  const id = newId("psh");

  await db.batch([
    db
      .delete(pushSubscriptions)
      .where(
        or(
          eq(pushSubscriptions.sessionId, sessionId),
          and(
            eq(pushSubscriptions.endpoint, input.endpoint),
            eq(pushSubscriptions.userId, user.id)
          )
        )
      ),
    db.insert(pushSubscriptions).values({
      id,
      userId: user.id,
      sessionId,
      endpoint: input.endpoint,
      p256dh: input.p256dh,
      auth: input.auth,
    }),
  ]);

  return { id };
};

/** Forget one of the person's subscriptions; false when it is not theirs. */
export const unsubscribe = async (
  db: Database,
  userId: string,
  id: string
): Promise<boolean> => {
  const gone = await db
    .delete(pushSubscriptions)
    .where(
      and(eq(pushSubscriptions.id, id), eq(pushSubscriptions.userId, userId))
    )
    .returning({ id: pushSubscriptions.id });

  return gone.length > 0;
};

/** What a notification says, as the app opens it (docs/PUSH.md): JSON, a few hundred bytes. */
export interface PushNotice {
  type: "mail";
  title: string;
  body: string;
  threadId: string;
  url: string;
}

const clip = (text: string, max: number): string =>
  text.length > max ? `${text.slice(0, max - 1)}…` : text;

/** VAPID's `sub`: the workspace's address when it is HTTPS, else its postmaster. */
const subjectOf = (env: Env): string =>
  env.APP_URL.startsWith("https://")
    ? new URL(env.APP_URL).origin
    : `mailto:postmaster@${env.MAIL_DOMAIN}`;

/** A notice nobody opened in a day is old news. */
const MAIL_TTL_SECONDS = 24 * 60 * 60;

/** Push `notice` to every subscription of the person; a subscription the relay calls gone is forgotten. */
export const pushToPerson = async (
  env: Env,
  db: Database,
  userId: string,
  notice: PushNotice,
  options: { fetch?: typeof fetch; now?: number; topic?: string } = {}
): Promise<Record<PushOutcome, number>> => {
  const counts: Record<PushOutcome, number> = { sent: 0, gone: 0, failed: 0 };

  const relay = pushRelayOrigin(env);

  if (!relay) {
    return counts;
  }

  const held = await db.query.pushSubscriptions.findMany({
    where: eq(pushSubscriptions.userId, userId),
  });

  const targets: typeof held = [];

  for (const target of held) {
    if (target.endpoint.startsWith(`${relay}${RELAY_PUSH_PATH}`)) {
      targets.push(target);
    } else {
      // `PUSH_RELAY_URL` names another relay since: nothing goes to the old one, and the app subscribes again.
      // oxlint-disable-next-line eslint/no-await-in-loop -- only after the relay changed: one delete each
      await db
        .delete(pushSubscriptions)
        .where(eq(pushSubscriptions.id, target.id));
    }
  }

  if (targets.length === 0) {
    return counts;
  }

  const key = await vapidKey(db, env);
  const message = JSON.stringify(notice);

  const outcomes = await Promise.all(
    targets.map(async (target) => ({
      id: target.id,
      outcome: await sendPush(target, message, {
        key,
        subject: subjectOf(env),
        ttl: MAIL_TTL_SECONDS,
        urgency: "normal",
        topic: options.topic,
        fetch: options.fetch ?? fetch,
        now: options.now ?? Date.now(),
      }),
    }))
  );

  for (const { id, outcome } of outcomes) {
    counts[outcome] += 1;

    if (outcome === "gone") {
      // oxlint-disable-next-line eslint/no-await-in-loop -- a gone subscription is rare: one delete each
      await db.delete(pushSubscriptions).where(eq(pushSubscriptions.id, id));
    }
  }

  return counts;
};

/**
 * Tell the mailbox's owner about a message that arrived, when it is news: the message itself unread and from someone
 * else, in the inbox, the conversation neither muted nor snoozed. Spam, a filter that archived or read it, imported
 * history and the owner's own message coming back through Email Routing say nothing. A failing relay never fails the
 * delivery: it is logged, and the mail is filed all the same.
 */
export const notifyNewMail = async (
  env: Env,
  db: Database,
  user: User,
  arrived: {
    threadId: string;
    messageId: string;
    /** The sender's name, or their address: what the notice is titled. */
    from: string;
    fromAddress: string;
    subject: string;
  },
  options: { fetch?: typeof fetch; now?: number } = {}
): Promise<void> => {
  if (!pushEnabled(env) || user.kind !== "person") {
    return;
  }

  try {
    const thread = await db.query.threads.findFirst({
      columns: { folder: true, muted: true, snoozedUntil: true },
      where: and(eq(threads.id, arrived.threadId), eq(threads.userId, user.id)),
    });

    if (thread?.folder !== "inbox" || thread.muted || thread.snoozedUntil) {
      return;
    }

    // The message's own state, never the conversation's count: older unread mail says nothing about this one.
    const message = await db.query.messages.findFirst({
      columns: { read: true, direction: true },
      where: and(
        eq(messages.id, arrived.messageId),
        eq(messages.userId, user.id)
      ),
    });

    if (!message || message.read || message.direction !== "inbound") {
      return;
    }

    // A message to one's own address comes back through Email Routing, often before the send has filed it.
    const own = await ownAddresses(db, user);

    if (own.has(arrived.fromAddress.toLowerCase())) {
      return;
    }

    const counts = await pushToPerson(
      env,
      db,
      user.id,
      {
        type: "mail",
        title: clip(arrived.from || "New mail", 100),
        body: clip(arrived.subject || "(no subject)", 200),
        threadId: arrived.threadId,
        url: `${new URL(env.APP_URL).origin}${threadHref(arrived.threadId)}`,
      },
      // A newer message in the same conversation replaces the notice of one not yet shown.
      { ...options, topic: arrived.threadId.slice(0, 32) }
    );

    if (counts.sent + counts.gone + counts.failed > 0) {
      console.log(
        JSON.stringify({ event: "push.mail", user: user.id, ...counts })
      );
    }
  } catch (error) {
    console.log(
      JSON.stringify({
        event: "push.failed",
        user: user.id,
        error: errorMessage(error),
      })
    );
  }
};
