/**
 * Workspace-wide switches an admin changes (`workspace_settings`): sharing outside the workspace (Settings → Drive) and
 * two-factor sign-in for everyone (Settings → People). A key without a row has its default, so a fresh database needs
 * no seed; the row records who changed it last, and when.
 */
import { eq, inArray, ne } from "drizzle-orm";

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
 * Whether every sign-in needs a second factor (`twoFactorRule` in `auth.server.ts` reads it for each session that
 * lacks one). Off unless an admin turned it on. Its row's `updated_at` is when it last changed, so while it is on,
 * when it was turned on: the grace period counts from there.
 */
const TWO_FACTOR_REQUIRED: Switch = {
  key: "security.two-factor-required",
  byDefault: false,
};

/**
 * How many days a person without a second factor goes on signing in with the password alone once two-factor sign-in
 * is required, counted from when it was turned on or, for someone added later, from when their account was made. No
 * row is no grace: the requirement holds at once, as it did before there was a grace period.
 */
const TWO_FACTOR_GRACE_DAYS = "security.two-factor-grace-days";

const DAY_MS = 24 * 60 * 60 * 1000;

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
      // A save that changes nothing keeps who changed it and when: the two-factor grace period counts from there.
      setWhere: ne(workspaceSettings.value, value),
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

/** The workspace's two-factor requirement: whether it is on, since when, and how many days of grace it gives. */
export interface TwoFactorRule {
  required: boolean;
  since: string | null;
  graceDays: number;
}

const graceDaysOf = (value: string | undefined) => {
  const days = Number(value);

  return Number.isInteger(days) && days > 0 ? days : 0;
};

/** The requirement and its grace period, in one query. */
export const twoFactorRule = async (db: Database): Promise<TwoFactorRule> => {
  const rows = await db
    .select({
      key: workspaceSettings.key,
      value: workspaceSettings.value,
      at: workspaceSettings.updatedAt,
    })
    .from(workspaceSettings)
    .where(
      inArray(workspaceSettings.key, [
        TWO_FACTOR_REQUIRED.key,
        TWO_FACTOR_GRACE_DAYS,
      ])
    );

  const of = (key: string) => rows.find((r) => r.key === key);
  const switchRow = of(TWO_FACTOR_REQUIRED.key);

  return {
    required: isOn(switchRow?.value, TWO_FACTOR_REQUIRED),
    since: switchRow?.at ?? null,
    graceDays: graceDaysOf(of(TWO_FACTOR_GRACE_DAYS)?.value),
  };
};

/**
 * When a person must have signed in with a second factor, or null while the workspace does not require one: the
 * later of the requirement's start and the person's account, plus the grace period. A moment at or before now means
 * a session without the factor reaches nothing but the setup.
 */
export const secondFactorDueAt = (
  rule: TwoFactorRule,
  personCreatedAt: string
): Date | null => {
  if (!rule.required) {
    return null;
  }

  const from = Math.max(
    rule.since ? Date.parse(rule.since) : 0,
    Date.parse(personCreatedAt) || 0
  );

  return new Date(from + rule.graceDays * DAY_MS);
};

/**
 * Require a second factor of everyone, or stop requiring it, with `graceDays` before it holds for each person. Once
 * it holds, a session signed in with the password alone reaches nothing but the setup of an authenticator app
 * (`/two-factor/setup`); nobody's sessions end. Saving it on again keeps the moment it was turned on, so a change of
 * the grace period moves every deadline by the difference alone.
 */
export const setTwoFactorRequired = async (
  db: Database,
  adminId: string,
  on: boolean,
  graceDays = 0
) => {
  await writeSwitch(db, TWO_FACTOR_REQUIRED, adminId, on);

  if (!on) {
    return;
  }

  const value = String(graceDaysOf(String(graceDays)));
  await db
    .insert(workspaceSettings)
    .values({ key: TWO_FACTOR_GRACE_DAYS, value, updatedBy: adminId })
    .onConflictDoUpdate({
      target: workspaceSettings.key,
      set: { value, updatedBy: adminId, updatedAt: nowIso() },
      setWhere: ne(workspaceSettings.value, value),
    });
};

/** The two-factor switch as Settings → People shows it, with its grace period and when that ends for the earliest. */
export const twoFactorRequiredSetting = async (db: Database) => {
  const [setting, rule] = await Promise.all([
    switchSetting(db, TWO_FACTOR_REQUIRED),
    twoFactorRule(db),
  ]);

  return { ...setting, graceDays: rule.graceDays };
};
