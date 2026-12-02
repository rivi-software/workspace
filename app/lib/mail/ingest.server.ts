import { eq } from "drizzle-orm";
import PostalMime from "postal-mime";

import { createDb } from "~/db";
import type { Database } from "~/db";
import { messages } from "~/db/schema";
import type { Address, User } from "~/db/schema";
import { defined, errorMessage } from "~/lib/guards";
import { notifyNewMail } from "~/lib/push/push.server";

import { htmlToText } from "../text";
import { parseAddress } from "./addresses";
import { fileMessage } from "./filing.server";
import { filterOutcome } from "./filters.server";
import { resolveDelivery } from "./groups.server";
import { parseAutocrypt } from "./pgp/autocrypt";
import type { Autocrypt } from "./pgp/autocrypt";
import { learnAutocrypt, openPgp } from "./pgp/inbound.server";
import type { PgpStatus } from "./pgp/pgp";
import { mailSignals } from "./spam";
import type { SpamSignals } from "./spam";
import { judgeMail, trainTokens } from "./spam.server";
import type { Judgement } from "./spam.server";
import { normalizeMessageId, splitReferences } from "./threading";
import { ownAddresses } from "./threads.server";
import { parseListUnsubscribe } from "./unsubscribe";
import type { Unsubscribe } from "./unsubscribe";
import { headerOf, isAutomatedMail, maybeAutoReply } from "./vacation.server";

export interface ParsedAttachment {
  filename: string;
  mimeType: string;
  content: Uint8Array;
  contentId: string | null;
  inline: boolean;
}

export interface ParsedMail {
  messageId: string;
  inReplyTo: string | null;
  references: string[];
  from: Address;
  to: Address[];
  cc: Address[];
  replyTo: Address | null;
  subject: string;
  text: string;
  html: string | null;
  /** The Date header as ISO when it parses, else the moment of parsing. */
  date: string;
  attachments: ParsedAttachment[];
  size: number;
  /** The sender's ways out of the mailing (List-Unsubscribe), when it names any. */
  unsubscribe: Unsubscribe | null;
  /** Sent by a machine or a list: nothing answers it automatically. */
  automated: boolean;
  /** What the headers tell the spam filter (Cloudflare's checks among them); null for a message without them. */
  signals: SpamSignals | null;
  /** The sender's key on an Autocrypt header, believed only of mail that passed DKIM (`learnAutocrypt`). */
  autocrypt: Autocrypt | null;
}

/** Where mail that arrives goes: Spam when it was judged spam, else as the filters say (the trash, the archive, the inbox). */
const arrivalFolder = (
  spam: boolean,
  outcome: { trash: boolean; skipInbox: boolean }
): "spam" | "trash" | "archive" | "inbox" => {
  if (spam) {
    return "spam";
  }

  if (outcome.trash) {
    return "trash";
  }

  return outcome.skipInbox ? "archive" : "inbox";
};

const addressesOf = (
  items: { address?: string; name?: string }[] | undefined
): Address[] =>
  (items ?? [])
    .filter((a) => a.address)
    .map((a) => ({
      email: defined(a.address, "the address").toLowerCase(),
      name: a.name || null,
    }));

/**
 * Everything the client keeps of a raw message. `fallbackFrom` is the envelope sender when the headers name none.
 * An import gives a `fallback` Message-ID (a stable one, so a rerun finds the message again) and date (when the
 * source received it) for a message whose headers lack them; mail that arrives gets a random one and now.
 */
export const parseRawEmail = async (
  raw: ArrayBuffer,
  fallbackFrom: string,
  fallback: { messageId?: string; date?: string } = {}
): Promise<ParsedMail> => {
  const parsed = await new PostalMime().parse(raw);
  const html = parsed.html ?? null;
  const text = parsed.text?.trim() || (html ? htmlToText(html) : "");

  const headerDate = parsed.date ? new Date(parsed.date) : null;
  const replyTo = addressesOf(parsed.replyTo)[0] ?? null;

  const from: Address = parsed.from?.address
    ? {
        email: parsed.from.address.toLowerCase(),
        name: parsed.from.name || null,
      }
    : parseAddress(fallbackFrom);

  const headers = parsed.headers ?? [];

  return {
    messageId:
      normalizeMessageId(parsed.messageId) ??
      fallback.messageId ??
      `<${crypto.randomUUID()}@local>`,
    inReplyTo: normalizeMessageId(parsed.inReplyTo),
    references: splitReferences(parsed.references),
    from,
    to: addressesOf(parsed.to),
    cc: addressesOf(parsed.cc),
    replyTo,
    subject: parsed.subject?.trim() || "(no subject)",
    text,
    html,
    date:
      headerDate && !Number.isNaN(headerDate.getTime())
        ? headerDate.toISOString()
        : (fallback.date ?? new Date().toISOString()),
    attachments: (parsed.attachments ?? []).map((a) => ({
      filename: a.filename || "attachment",
      mimeType: a.mimeType || "application/octet-stream",
      content:
        // oxlint-disable-next-line anti-slop/no-runtime-typeof -- postal-mime hands over a string for a text attachment and an ArrayBuffer for the rest
        typeof a.content === "string"
          ? new TextEncoder().encode(a.content)
          : new Uint8Array(a.content),
      contentId: a.contentId ? a.contentId.replaceAll(/^<|>$/gu, "") : null,
      inline: a.disposition === "inline" || (!!a.contentId && !a.disposition),
    })),
    size: raw.byteLength,
    unsubscribe: parseListUnsubscribe(
      headerOf(headers, "List-Unsubscribe"),
      headerOf(headers, "List-Unsubscribe-Post")
    ),
    automated: isAutomatedMail(headers, from.email),
    signals: mailSignals(headers),
    autocrypt: parseAutocrypt(headerOf(headers, "Autocrypt")),
  };
};

/**
 * A message with what OpenPGP protects in it opened for `user` (`pgp/inbound.server.ts`): a PGP/MIME message is parsed
 * again with its protected part in place, an inline one gets its opened text and files. What describes the message
 * (its addresses, ids, date, the headers the spam filter reads) stays the outer message's; the subject may come from
 * the protected headers. A message without OpenPGP, or one that could not be read, comes back as it was.
 */
export const openPgpMail = async (
  env: Env,
  db: Database,
  user: Pick<User, "id">,
  raw: ArrayBuffer,
  parsed: ParsedMail,
  options: { fetch?: typeof fetch } = {}
): Promise<{ mail: ParsedMail; pgp: PgpStatus | null }> => {
  let opened: Awaited<ReturnType<typeof openPgp>>;

  try {
    opened = await openPgp(
      env,
      db,
      user,
      {
        raw,
        from: parsed.from.email,
        text: parsed.text,
        attachments: parsed.attachments,
      },
      options
    );
  } catch (error) {
    // The message matters more than its signature: it is filed as it came.
    console.log(
      JSON.stringify({
        event: "pgp.open_failed",
        user: user.id,
        error: errorMessage(error),
      })
    );

    return { mail: parsed, pgp: null };
  }

  if (opened.kind === "none") {
    return { mail: parsed, pgp: null };
  }

  if (opened.kind === "shut") {
    return { mail: parsed, pgp: opened.pgp };
  }

  if (opened.kind === "inline") {
    return {
      mail: {
        ...parsed,
        text: opened.text,
        html: null,
        attachments: opened.attachments,
      },
      pgp: opened.pgp,
    };
  }

  const inner = await parseRawEmail(opened.message.buffer, parsed.from.email, {
    messageId: parsed.messageId,
    date: parsed.date,
  });

  return {
    mail: {
      ...parsed,
      subject: inner.subject,
      text: inner.text,
      html: inner.html,
      attachments: inner.attachments,
    },
    pgp: opened.pgp,
  };
};

/**
 * The one mailbox an address is filed in: a person's own address or alias, or a shared group's mailbox, `+tags`
 * ignored. Null for no mailbox, and for a distribution group, which files in several (`resolveDelivery`).
 */
export const resolveMailbox = async (
  db: Database,
  address: string
): Promise<User | null> => {
  const delivery = await resolveDelivery(db, address);

  return delivery && !delivery.distributedBy
    ? (delivery.mailboxes[0] ?? null)
    : null;
};

export type IngestResult =
  | {
      status: "stored";
      threadId: string;
      messageId: string;
      created: boolean;
      /** What the spam filter made of it (`judgeMail`), the words left out. */
      judgement: Omit<Judgement, "tokens">;
    }
  /** The mailbox already holds this Message-ID: a redelivery, or the owner's own copy of a message they sent. */
  | { status: "duplicate"; threadId: string; messageId: string }
  | { status: "no-mailbox" }
  /** A distribution group's address: filed in each member's mailbox, each with its own result. */
  | {
      status: "distributed";
      deliveries: { userId: string; result: MailboxResult }[];
    };

/** What filing in one mailbox answers. */
export type MailboxResult = Exclude<
  IngestResult,
  { status: "no-mailbox" } | { status: "distributed" }
>;

/**
 * File a parsed message in the mailbox of `recipient` (the envelope address Email Routing delivered it to), as mail
 * that arrives (`fileMessage`). The owner's filters and the spam filter decide where the thread goes and what marks
 * it; what the spam filter learns from it is learnt once it is filed.
 */
export const ingestInboundEmail = async (
  env: Env,
  raw: ArrayBuffer | null,
  arrived: ParsedMail,
  recipient: string,
  options: { fetch?: typeof fetch } = {}
): Promise<IngestResult> => {
  const db = createDb(env.DB);
  const delivery = await resolveDelivery(db, recipient);

  if (!delivery) {
    return { status: "no-mailbox" };
  }

  if (!delivery.distributedBy) {
    return fileInMailbox(
      env,
      db,
      defined(delivery.mailboxes[0], "the mailbox"),
      raw,
      arrived,
      options
    );
  }

  // Each member's own copy, in turn: a member who also got it straight (To: them and the group) has it once,
  // deduplicated on its Message-ID, and one mailbox that fails never keeps the others from theirs.
  const deliveries: { userId: string; result: MailboxResult }[] = [];

  for (const member of delivery.mailboxes) {
    // oxlint-disable-next-line eslint/no-await-in-loop -- one member at a time: each filing runs its own queries, and a group is small
    const result = await fileInMailbox(env, db, member, raw, arrived, options);
    deliveries.push({ userId: member.id, result });
  }

  return { status: "distributed", deliveries };
};

/** File a parsed message in one mailbox, as mail that arrives: its owner's filters, the spam filter, OpenPGP. */
const fileInMailbox = async (
  env: Env,
  db: Database,
  user: User,
  raw: ArrayBuffer | null,
  arrived: ParsedMail,
  options: { fetch?: typeof fetch }
): Promise<MailboxResult> => {
  // Opened with this mailbox's key: a message delivered to two mailboxes is opened by each.
  const { mail: p, pgp } = raw
    ? await openPgpMail(env, db, user, raw, arrived, options)
    : { mail: arrived, pgp: null };

  // Decided in `place`, once the conversation is known; a duplicate is never judged.
  // SAFETY: `place` assigns it inside a callback, which flow analysis does not follow: a bare `null` would narrow to `never` below.
  let judgement = null as Judgement | null;

  const filed = await fileMessage(env, db, user, {
    policy: "arrival",
    mail: { ...p, pgp },
    raw,
    place: async (thread) => {
      const outcome = await filterOutcome(db, user.id, {
        from: p.from,
        to: p.to,
        cc: p.cc,
        subject: p.subject,
        text: p.text,
        hasAttachment: p.attachments.some((a) => !a.inline),
      });

      judgement = await judgeMail(db, user, p, {
        thread,
        filter: outcome,
        mailDomain: env.MAIL_DOMAIN,
      });

      return {
        folder: arrivalFolder(judgement.spam, outcome),
        starred: outcome.star,
        labelIds: outcome.labelIds,
        read: outcome.markRead,
        spam: { check: judgement.check, learned: judgement.learn },
      };
    },
  });

  if (filed.status === "duplicate") {
    return filed;
  }

  const { tokens, ...judged } = defined(judgement, "the judgement");

  // A key from mail judged spam is a key from someone who may not be who they say.
  if (!judged.spam) {
    await learnAutocrypt(env, db, user, p);
  }

  if (judged.learn) {
    try {
      await trainTokens(db, user.id, tokens, {
        spam: judged.learn === "spam" ? 1 : 0,
        ham: judged.learn === "ham" ? 1 : 0,
      });
    } catch (error) {
      // What the filter would have learnt is lost; the message is not.
      await db
        .update(messages)
        .set({ spamLearned: null })
        .where(eq(messages.id, filed.messageId));
      console.log(
        JSON.stringify({
          event: "spam.learn_failed",
          user: user.id,
          error: errorMessage(error),
        })
      );
    }
  }

  // The owner's apps hear of it (docs/PUSH.md) when it is news; a failing relay never fails the delivery.
  if (!judged.spam) {
    await notifyNewMail(
      env,
      db,
      user,
      {
        threadId: filed.threadId,
        messageId: filed.messageId,
        from: p.from.name || p.from.email,
        fromAddress: p.from.email,
        subject: p.subject,
      },
      options
    );
  }

  return {
    status: "stored",
    threadId: filed.threadId,
    messageId: filed.messageId,
    created: filed.created,
    judgement: judged,
  };
};

/** Cloudflare Email Workers entrypoint: one call per envelope recipient. Mail for no mailbox is refused, so the sender learns. */
export const handleInboundEmail = async (
  message: ForwardableEmailMessage,
  env: Env
): Promise<IngestResult> => {
  const raw = await new Response(message.raw).arrayBuffer();
  const parsed = await parseRawEmail(raw, message.from);
  const result = await ingestInboundEmail(env, raw, parsed, message.to);

  if (result.status === "no-mailbox") {
    message.setReject("No such mailbox");
  }

  // Spam gets no automatic reply (its sender is often forged).
  if (result.status === "stored" && !result.judgement.spam) {
    const db = createDb(env.DB);
    const owner = await resolveMailbox(db, message.to);

    // The vacation responder, to a person, never to a machine or a list; a group's mail gets no answer, nor does
    // a distribution group's member answer for it (`distributed` never comes here).
    if (owner?.kind === "person" && !parsed.automated) {
      await maybeAutoReply(env, owner, await ownAddresses(db, owner), {
        messageId: parsed.messageId,
        references: parsed.references,
        from: parsed.from,
        subject: parsed.subject,
      });
    }
  }

  console.log(
    JSON.stringify({
      event: "email.inbound",
      from: message.from,
      to: message.to,
      status: result.status,
      threadId: result.status === "stored" ? result.threadId : null,
      // A distribution group's copies: how many of its members it was filed for.
      members:
        result.status === "distributed" ? result.deliveries.length : null,
      size: message.rawSize,
      // How the spam filter decided, with the points and the rules that held; never the text.
      spam:
        result.status === "stored"
          ? {
              spam: result.judgement.spam,
              verdict: result.judgement.verdict,
              score: result.judgement.score,
              rules: result.judgement.rules,
            }
          : null,
    })
  );

  return result;
};
