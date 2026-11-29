// Two-factor sign-in required of everyone (Settings → People, `twoFactorRequired` in
// `app/lib/workspace-settings.server.ts`): a session signed in with the password alone reaches nothing but the
// authenticator app's setup, the API refuses it, enrolling from it turns it into a two-factor session, and nobody
// turns a second factor off or sets up another one past it.
import { env, exports } from "cloudflare:workers";
import { afterEach, describe, expect, it } from "vitest";

import { passkeys } from "~/db/schema";
import type { User } from "~/db/schema";
import {
  amrForSignIn,
  authFor,
  getSessionIdentity,
  getSessionState,
  secondFactorChangeRefusal,
} from "~/lib/auth.server";
import { peopleIntent, peopleSettings } from "~/lib/people.server";
import { passwordSignIn } from "~/lib/sign-in.server";
import {
  setTwoFactorRequired,
  twoFactorRequired,
} from "~/lib/workspace-settings.server";

import { base32Text, cookiesOf, enrolAuthenticator } from "./authenticator";
import {
  PASSWORD,
  adminMailbox,
  db,
  defined,
  formOf,
  mailbox,
  sessionCookieOf,
  sessionFor,
  tokenOf,
  userOf,
  withCookie,
} from "./fixtures";

const { origin } = new URL(env.APP_URL);

/** The switch, on or off, as an admin sets it. */
const requireTwoFactor = async (on: boolean) => {
  const admin = await adminMailbox("tfr-admin", "Tfr Admin");
  await setTwoFactorRequired(db, admin.id, on);
};

/** What the session behind a `cookie` header says about the person and its sign-in. */
const stateOf = async (cookie: string) => {
  const state = await getSessionState(withCookie(cookie), env, db);

  return state && { amr: state.session.amr, owes: state.owesSecondFactor };
};

/** Better Auth's headers for a browser that sends `cookie`, from this origin. */
const browser = (cookie: string) => new Headers({ cookie, origin });

/** A passkey of the person's, as the plugin stores one. */
const addPasskey = async (user: User) => {
  await db.insert(passkeys).values({
    id: `pk_${user.id}`,
    userId: user.id,
    name: "Laptop",
    publicKey: "key",
    credentialID: `credential-${user.id}`,
    counter: 0,
    deviceType: "multiDevice",
    backedUp: true,
  });
};

/** The password form's post to `/drive`, from its own client so the throttles stay apart. */
const signIn = (user: User, ip: string) =>
  passwordSignIn(
    new Request(`${env.APP_URL}/login`, {
      method: "POST",
      headers: { "cf-connecting-ip": ip },
    }),
    env,
    db,
    { email: user.email, password: PASSWORD, next: "/drive" }
  );

/** The status a Better Auth call throws with, or `ok`. */
const outcome = async (call: () => Promise<object>) => {
  try {
    await call();

    return "ok";
  } catch (error) {
    return error instanceof Error && "status" in error
      ? String(error.status)
      : String(error);
  }
};

describe("two-factor sign-in, required", () => {
  afterEach(async () => {
    await requireTwoFactor(false);
  });

  it("is off until an admin turns it on, and a password session then reaches nothing", async () => {
    const user = await mailbox("tfr-password", "Password Only");
    const before = await sessionFor(user);
    const off = await twoFactorRequired(db);
    const beforeUser = await userOf(before);

    await requireTwoFactor(true);
    const after = await sessionFor(user);

    expect({
      off,
      beforeUser: beforeUser?.id,
      // A session made before the switch says `pwd` too: it owes the factor all the same.
      before: await stateOf(before),
      after: await stateOf(after),
      user: await userOf(after),
      identity: await getSessionIdentity(withCookie(after), env, db),
    }).toStrictEqual({
      off: false,
      beforeUser: user.id,
      before: { amr: "pwd", owes: true },
      after: { amr: "pwd", owes: true },
      user: null,
      identity: null,
    });
  });

  it("answers the API with a 403 for a token signed in with the password alone", async () => {
    const user = await mailbox("tfr-api");
    const cookie = await sessionFor(user);
    await requireTwoFactor(true);

    const res = await exports.default.fetch(`${env.APP_URL}/api/v1/me`, {
      headers: { authorization: `Bearer ${tokenOf(cookie)}` },
    });

    expect([res.status, await res.json()]).toStrictEqual([
      403,
      {
        ok: false,
        error:
          "This workspace requires two-factor sign-in. Set up an authenticator app in the browser, then sign in again with its code.",
        code: "two_factor_required",
      },
    ]);
  });

  it("sends a password sign-in to the setup, and one with the app's code on to where it was going", async () => {
    const plain = await mailbox("tfr-form");
    const withApp = await mailbox("tfr-form-app");
    await enrolAuthenticator(withApp);
    await requireTwoFactor(true);

    const [toSetup, toCode] = await Promise.all([
      signIn(plain, "198.51.100.40"),
      signIn(withApp, "198.51.100.41"),
    ]);

    expect([
      toSetup.headers.get("location"),
      toCode.headers.get("location"),
    ]).toStrictEqual([
      "/two-factor/setup?next=%2Fdrive",
      "/two-factor?next=%2Fdrive",
    ]);
  });

  it("makes the session two-factor once the person sets up the authenticator app from it", async () => {
    const user = await mailbox("tfr-enrol");
    await requireTwoFactor(true);
    const cookie = await sessionFor(user);
    const auth = await authFor(env);

    const enabled = await auth.api.enableTwoFactor({
      body: { password: PASSWORD },
      headers: browser(cookie),
    });

    if (enabled.method !== "totp") {
      throw new Error("Better Auth enrolled no authenticator app");
    }

    const secret = defined(
      new URL(enabled.totpURI).searchParams.get("secret"),
      "the TOTP secret"
    );

    // The app shows the code for the secret it scanned; Better Auth reads the base32 as its own `generateTOTP` does.
    const { code } = await auth.api.generateTOTP({
      body: { secret: base32Text(secret) },
    });

    const res = await auth.api.verifyTOTP({
      body: { code },
      headers: browser(cookie),
      asResponse: true,
    });

    const renewed = defined(sessionCookieOf(res), "the renewed session");
    const renewedUser = await userOf(renewed);

    expect({
      status: res.status,
      renewed: await stateOf(renewed),
      user: renewedUser?.id,
    }).toStrictEqual({
      status: 200,
      renewed: { amr: "pwd otp mfa", owes: false },
      user: user.id,
    });
  });

  it("lets a password session set up nothing for a person with a passkey, and nobody turn the app off", async () => {
    const withPasskey = await mailbox("tfr-passkey");
    await addPasskey(withPasskey);
    const withApp = await mailbox("tfr-keeps-app");
    const app = await enrolAuthenticator(withApp);
    const auth = await authFor(env);
    await requireTwoFactor(true);

    const passwordOnly = await sessionFor(withPasskey);

    // The app's owner signs in with both factors, and still cannot turn it off.
    const step = await auth.api.signInEmail({
      body: { email: withApp.email, password: PASSWORD },
      headers: browser(""),
      asResponse: true,
    });

    const done = await auth.api.verifyTOTP({
      body: { code: await app.code() },
      headers: browser(cookiesOf(step)),
      asResponse: true,
    });

    const twoFactors = defined(sessionCookieOf(done), "a two-factor session");

    expect({
      enable: await outcome(() =>
        auth.api.enableTwoFactor({
          body: { password: PASSWORD },
          headers: browser(passwordOnly),
        })
      ),
      registerPasskey: await outcome(() =>
        auth.api.generatePasskeyRegistrationOptions({
          headers: browser(passwordOnly),
        })
      ),
      twoFactors: await stateOf(twoFactors),
      disable: await outcome(() =>
        auth.api.disableTwoFactor({
          body: { password: PASSWORD },
          headers: browser(twoFactors),
        })
      ),
      backupCodes: await outcome(() =>
        auth.api.generateBackupCodes({
          body: { password: PASSWORD },
          headers: browser(twoFactors),
        })
      ),
    }).toStrictEqual({
      enable: "FORBIDDEN",
      registerPasskey: "FORBIDDEN",
      twoFactors: { amr: "pwd otp mfa", owes: false },
      disable: "FORBIDDEN",
      backupCodes: "ok",
    });
  });

  it("is turned on by an admin who has a second factor, and loaded with People", async () => {
    const admin = await adminMailbox("tfr-admin", "Tfr Admin");
    const member = await mailbox("tfr-member");
    const on = formOf({ intent: "two-factor-required", on: "on" });
    const off = formOf({ intent: "two-factor-required" });

    const refusedMember = await peopleIntent(db, env, member, on);
    const refusedAdmin = await peopleIntent(db, env, admin, on);
    await addPasskey(admin);
    const turnedOn = await peopleIntent(db, env, admin, on);
    const loaded = await peopleSettings(db, env, admin);
    const turnedOff = await peopleIntent(db, env, admin, off);

    expect({
      refusedMember,
      refusedAdmin,
      turnedOn: turnedOn.message?.startsWith("Two-factor sign-in is required"),
      loaded: { on: loaded.twoFactor.on, by: loaded.twoFactor.updatedBy },
      turnedOff,
      now: await twoFactorRequired(db),
    }).toStrictEqual({
      refusedMember: { error: "Only an admin can manage people." },
      refusedAdmin: {
        error:
          "Set up your own authenticator app or a passkey first, under Settings → Account.",
      },
      turnedOn: true,
      loaded: { on: true, by: admin.name },
      turnedOff: { message: "Two-factor sign-in is no longer required." },
      now: false,
    });
  });
});

/** Whether the guard refuses `path` to a session, everything else as `over` says. */
const refusal = (
  path: string,
  over: Partial<Parameters<typeof secondFactorChangeRefusal>[0]> = {}
) =>
  secondFactorChangeRefusal({
    path,
    required: true,
    signedInWithTwoFactors: false,
    twoFactorEnabled: false,
    hasPasskey: false,
    ...over,
  }) !== null;

describe("what a session says and may change", () => {
  it("adds the code's factor to the session that turned the app on", () => {
    expect([
      amrForSignIn({
        path: "/two-factor/verify-totp",
        authenticatorData: null,
        twoFactorEnabled: false,
        current: "pwd",
      }),
      amrForSignIn({
        path: "/two-factor/verify-totp",
        authenticatorData: null,
        twoFactorEnabled: false,
        current: "pop",
      }),
    ]).toStrictEqual(["pwd otp mfa", "pop otp mfa"]);
  });

  it("refuses a change of second factors by who has what", () => {
    expect({
      notRequired: refusal("/two-factor/disable", { required: false }),
      otherPath: refusal("/sign-out"),
      firstApp: refusal("/two-factor/enable"),
      firstAppCode: refusal("/two-factor/verify-totp"),
      firstPasskey: refusal("/passkey/generate-register-options"),
      besidePasskey: refusal("/two-factor/enable", { hasPasskey: true }),
      newAppSecret: refusal("/two-factor/enable", { twoFactorEnabled: true }),
      secret: refusal("/two-factor/get-totp-uri", { twoFactorEnabled: true }),
      withTwoFactors: refusal("/passkey/generate-register-options", {
        signedInWithTwoFactors: true,
      }),
      disable: refusal("/two-factor/disable", { signedInWithTwoFactors: true }),
    }).toStrictEqual({
      notRequired: false,
      otherPath: false,
      firstApp: false,
      firstAppCode: false,
      firstPasskey: true,
      besidePasskey: true,
      newAppSecret: true,
      secret: true,
      withTwoFactors: false,
      disable: true,
    });
  });
});
