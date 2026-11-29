/**
 * Workspace-wide switches an admin changes (`workspace_settings`): sharing outside the workspace (Settings → Drive) and
 * two-factor sign-in for everyone (Settings → People). A key without a row has its default, so a fresh database needs
 * no seed; the row records who changed it last, and when.
 */
import { eq } from "drizzle-orm";

import type { Database } from "~/db";
import { users, workspaceSettings } from "~/db/schema";

import { nowIso } from "./ids";

/** A switch: its key and its state when no admin has set it. */
interface Switch {
  key: string;
  byDefault: boolean;
}

/** Whether people may share Drive's files and folders outside the workspace (#2836). On unless an admin turned it off. */
const EXTERNAL_SHARING: Switch = {
  key: "drive.external-sharing",
  byDefault: true,
};

/**
 * Whether every sign-in needs a second factor (`twoFactorRequired` in `auth.server.ts` reads it for each session that
 * lacks one). Off unless an admin turned it on.
 */
const TWO_FACTOR_REQUIRED: Switch = {
  key: "security.two-factor-required",
  byDefault: false,
};

const isOn = (value: string | undefined, s: Switch) =>
  value === undefined ? s.byDefault : value === "on";

const readSwitch = async (db: Database, s: Switch): Promise<boolean> => {
  const row = await db.query.workspaceSettings.findFirst({
    where: eq(workspaceSettings.key, s.key),
  });

  return isOn(row?.value, s);
};

const writeSwitch = async (
  db: Database,
  s: Switch,
  adminId: string,
  on: boolean
) => {
  const value = on ? "on" : "off";
  await db
    .insert(workspaceSettings)
    .values({ key: s.key, value, updatedBy: adminId })
    .onConflictDoUpdate({
      target: workspaceSettings.key,
      set: { value, updatedBy: adminId, updatedAt: nowIso() },
    });
};

/** A switch as its Settings tab shows it: its state, and who set it last, and when. */
const switchSetting = async (db: Database, s: Switch) => {
  const [row] = await db
    .select({
      value: workspaceSettings.value,
      at: workspaceSettings.updatedAt,
      by: users.name,
    })
    .from(workspaceSettings)
    .leftJoin(users, eq(users.id, workspaceSettings.updatedBy))
    .where(eq(workspaceSettings.key, s.key));

  return {
    on: isOn(row?.value, s),
    updatedBy: row?.by ?? null,
    updatedAt: row?.at ?? null,
  };
};

export type SwitchSetting = Awaited<ReturnType<typeof switchSetting>>;

export const externalSharingOn = (db: Database): Promise<boolean> =>
  readSwitch(db, EXTERNAL_SHARING);

/**
 * Turn sharing outside the workspace on or off. Off, nobody makes a link or an invite and every existing one answers
 * as if it did not exist; nothing is deleted, so turning it on again brings them back as they were.
 */
export const setExternalSharing = (
  db: Database,
  adminId: string,
  on: boolean
) => writeSwitch(db, EXTERNAL_SHARING, adminId, on);

/** The sharing switch as Settings → Drive shows it. */
export const externalSharingSetting = (db: Database) =>
  switchSetting(db, EXTERNAL_SHARING);

export const twoFactorRequired = (db: Database): Promise<boolean> =>
  readSwitch(db, TWO_FACTOR_REQUIRED);

/**
 * Require a second factor of everyone, or stop requiring it. On, a session signed in with the password alone reaches
 * nothing but the setup of an authenticator app (`/two-factor/setup`); nobody's sessions end.
 */
export const setTwoFactorRequired = (
  db: Database,
  adminId: string,
  on: boolean
) => writeSwitch(db, TWO_FACTOR_REQUIRED, adminId, on);

/** The two-factor switch as Settings → People shows it. */
export const twoFactorRequiredSetting = (db: Database) =>
  switchSetting(db, TWO_FACTOR_REQUIRED);
