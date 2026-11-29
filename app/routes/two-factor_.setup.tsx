import { createFileRoute, redirect } from "@tanstack/react-router";
import { createServerFn } from "@tanstack/react-start";
import { getRequest } from "@tanstack/react-start/server";
import { env } from "cloudflare:workers";
import { eq } from "drizzle-orm";
import { z } from "zod";

import { AuthShell } from "~/components/auth-shell";
import { TwoFactor } from "~/components/two-factor";
import { Button, Notice } from "~/components/ui";
import { createDb } from "~/db";
import { passkeys } from "~/db/schema";
import { getSessionState } from "~/lib/auth.server";
import { safeNext } from "~/lib/sign-in.server";

const searchSchema = z.object({
  next: z.string().optional(),
});

/**
 * Who is here, for a session that owes the second factor the workspace requires; anyone else goes on: to the sign-in
 * without a session, to `next` with one that needs nothing more.
 */
const getSetup = createServerFn()
  .validator((data: { next?: string }) => data)
  .handler(async ({ data }) => {
    const db = createDb(env.DB);
    const request = getRequest();
    const next = safeNext(data.next ?? "/mail", new URL(request.url).origin);
    const state = await getSessionState(request, env, db);

    if (!state) {
      throw redirect({ href: `/login?${new URLSearchParams({ next })}` });
    }

    if (!state.owesSecondFactor) {
      throw redirect({ href: next });
    }

    const passkey = await db.query.passkeys.findFirst({
      columns: { id: true },
      where: eq(passkeys.userId, state.user.id),
    });

    return {
      appName: env.APP_NAME,
      name: state.user.name,
      // A person with a second factor already signed in without it (with the password before the requirement, or
      // through Duo's bypass): they sign in again with it, and a session without it sets up nothing (`auth.server.ts`).
      hasSecondFactor: state.user.twoFactorEnabled || !!passkey,
    };
  });

/**
 * The setup the workspace asks of a session signed in with the password alone while two-factor sign-in is required
 * (Settings → People): the authenticator app, the same steps as under Settings → Account. Once it is on, Better Auth
 * makes the session anew with the code's factor, the loader runs again and sends the person on to `next`.
 */
const TwoFactorSetup = () => {
  const { appName, name, hasSecondFactor } = Route.useLoaderData();

  return (
    <AuthShell appName={appName} subtitle="Set up two-factor sign-in">
      <div className="space-y-4">
        {hasSecondFactor ? (
          <Notice tone="neutral">
            This workspace requires two-factor sign-in, and this sign-in had one
            factor only. Sign out, then sign in again with your authenticator
            app or passkey.
          </Notice>
        ) : (
          <>
            <p className="text-base">
              Hi {name}. This workspace requires a second factor when you sign
              in: a code from an authenticator app (1Password, Google
              Authenticator, Authy…) after your password. Set one up to go on.
            </p>
            <TwoFactor enabled={false} />
          </>
        )}
        <form method="post" action="/logout" className="text-center">
          <Button type="submit" variant="ghost" size="sm">
            Sign out
          </Button>
        </form>
      </div>
    </AuthShell>
  );
};

export const Route = createFileRoute("/two-factor_/setup")({
  validateSearch: searchSchema,
  loaderDeps: ({ search }) => ({ next: search.next }),
  loader: ({ deps }) => getSetup({ data: deps }),
  head: ({ loaderData }) => ({
    meta: [
      {
        title: `Set up two-factor sign-in · ${loaderData?.appName ?? "Workspace"}`,
      },
    ],
  }),
  component: TwoFactorSetup,
});
