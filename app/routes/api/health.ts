import { createFileRoute } from "@tanstack/react-router";
import { env } from "cloudflare:workers";

export const Route = createFileRoute("/api/health")({
  server: {
    handlers: {
      // The iPhone and Android apps read it to tell a workspace from any other site before they send a password to
      // the address a person typed. Their HTTP clients need no CORS header; it lets a page on another origin read it
      // too, which is harmless since what it answers is no secret.
      GET: () =>
        Response.json(
          {
            ok: true,
            app: env.APP_NAME,
            mailDomain: env.MAIL_DOMAIN,
            time: new Date().toISOString(),
          },
          { headers: { "Access-Control-Allow-Origin": "*" } }
        ),
    },
  },
});
