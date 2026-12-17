import { sanitizeSetTimes } from '../engine/setTimesSchedule';
import { FirebaseApp, getApps, initializeApp, deleteApp } from 'firebase/app';
import {
  Auth,
  GoogleAuthProvider,
  User,
  getAuth,
  onAuthStateChanged,
  signInWithPopup,
  signOut,
} from 'firebase/auth';
import {
  CollectionReference,
  DocumentData,
  DocumentSnapshot,
  Firestore,
  UpdateData,
  arrayUnion,
  collection,
  deleteDoc as firestoreDeleteDoc,
  deleteField,
  doc,
  getDoc as firestoreGetDoc,
  getDocs as firestoreGetDocs,
  getFirestore,
  onSnapshot,
  query,
  serverTimestamp,
  setDoc as firestoreSetDoc,
  Timestamp,
  updateDoc as firestoreUpdateDoc,
  where,
  writeBatch,
} from 'firebase/firestore';
import {
  INVITE_CODE_LENGTH_MESSAGE,
  INVITE_CODE_TYPO_MESSAGE,
  INVITE_LIFETIME_MILLIS,
  generateInviteCode,
  parseInviteCode,
} from './inviteCodes';
import {
  AlertQuality,
  AuthorIdentity,
  GoogleUserSummary,
  ScheduleRuleType,
  SyncEntityType,
} from '../models/types';
import { DEFAULT_SAGE_COLOR_ARGB } from '../utils/colorCodec';
import {
  CadenceSyncSnapshot,
  CURRENT_BACKUP_SCHEMA_VERSION,
  FirebaseWebConfigOverride,
  SyncEventLogRecord,
  SyncProfileRecord,
  SyncRoutineRecord,
  SyncTagRecord,
  SyncTombstoneRecord,
} from './syncTypes';

export const CADENCE_FIREBASE_PROJECT_ID = 'gen-lang-client-0071358815';
export const CADENCE_FIRESTORE_DATABASE_ID =
  'ai-studio-android-cadence-497afb5e-7bd2-4d5f-ad18-55dd6744702c';
const FIREBASE_CONFIG_OVERRIDE_KEY = 'cadence.web.firebase_config.v1';

// ---------------------------------------------------------------------------------------
// Firestore calls that say which document was refused. Firestore's own "Missing or
// insufficient permissions" doesn't, which makes a rules problem hard to find.

type DocRef = Parameters<typeof firestoreGetDoc>[0];
type QueryRef = Parameters<typeof firestoreGetDocs>[0];

function refPath(ref: unknown): string {
  const r = ref as { path?: string; _query?: { path?: { segments?: string[] } } };
  return r.path ?? r._query?.path?.segments?.join('/') ?? 'a query';
}

async function described<T>(action: string, ref: unknown, run: () => Promise<T>): Promise<T> {
  try {
    return await run();
  } catch (e) {
    const code = (e as { code?: string }).code;
    if (code === 'permission-denied') {
      const where = `${action} ${refPath(ref)}`;
      console.error(`[Cadence sync] Refused by Firestore rules: ${where}`, e);
      // Plain words in the app; the technical part goes to "Copy Error Details".
      const err = new Error(
        'Google Cloud turned down part of this sync, so it stopped. Nothing on this device changed. Copy the details to get help.',
      );
      (err as Error & { code?: string; details?: string }).code = code;
      (err as Error & { details?: string }).details = `permission-denied: ${where}`;
      throw err;
    }
    throw e;
  }
}

const setDoc = ((ref: DocRef, data: unknown, options?: unknown) =>
  described('write', ref, () =>
    options === undefined
      ? firestoreSetDoc(ref as never, data as never)
      : firestoreSetDoc(ref as never, data as never, options as never),
  )) as typeof firestoreSetDoc;
const updateDoc = ((ref: DocRef, ...rest: unknown[]) =>
  described('update', ref, () => (firestoreUpdateDoc as (...a: unknown[]) => Promise<void>)(ref, ...rest))) as typeof firestoreUpdateDoc;
const deleteDoc = ((ref: DocRef) => described('delete', ref, () => firestoreDeleteDoc(ref))) as typeof firestoreDeleteDoc;
const getDoc = ((ref: DocRef) => described('read', ref, () => firestoreGetDoc(ref))) as typeof firestoreGetDoc;
const getDocs = ((ref: QueryRef) => described('read', ref, () => firestoreGetDocs(ref))) as typeof firestoreGetDocs;

/** A stored code in the current format, or null (none, or a pre-keycard code). */
export function normalizeInviteCode(raw: string): string | null {
  const parsed = parseInviteCode(raw);
  return parsed.ok ? parsed.code : null;
}

export function loadFirebaseConfigOverride(): FirebaseWebConfigOverride {
  const env = (import.meta as unknown as { env?: Record<string, string | undefined> }).env ?? {};
  const defaults: FirebaseWebConfigOverride = {
    apiKey: env.VITE_FIREBASE_API_KEY ?? '',
    appId: env.VITE_FIREBASE_APP_ID ?? '',
    authDomain: env.VITE_FIREBASE_AUTH_DOMAIN ?? `${CADENCE_FIREBASE_PROJECT_ID}.firebaseapp.com`,
    projectId: env.VITE_FIREBASE_PROJECT_ID ?? CADENCE_FIREBASE_PROJECT_ID,
    storageBucket:
      env.VITE_FIREBASE_STORAGE_BUCKET ?? `${CADENCE_FIREBASE_PROJECT_ID}.firebasestorage.app`,
    messagingSenderId: env.VITE_FIREBASE_MESSAGING_SENDER_ID ?? '',
  };
  if (typeof window === 'undefined' || !window.localStorage) return defaults;
  try {
    const raw = window.localStorage.getItem(FIREBASE_CONFIG_OVERRIDE_KEY);
    if (!raw) return defaults;
    const saved = JSON.parse(raw) as Partial<FirebaseWebConfigOverride>;
    return {
      apiKey: (saved.apiKey ?? defaults.apiKey).trim(),
      appId: (saved.appId ?? defaults.appId).trim(),
      authDomain: (saved.authDomain ?? defaults.authDomain).trim(),
      projectId: (saved.projectId ?? defaults.projectId).trim(),
      storageBucket: (saved.storageBucket ?? defaults.storageBucket).trim(),
      messagingSenderId: (saved.messagingSenderId ?? defaults.messagingSenderId).trim(),
    };
  } catch {
    return defaults;
  }
}

export function saveFirebaseConfigOverride(cfg: FirebaseWebConfigOverride): void {
  if (typeof window !== 'undefined' && window.localStorage) {
    window.localStorage.setItem(FIREBASE_CONFIG_OVERRIDE_KEY, JSON.stringify(cfg));
  }
  // Reset cached Firebase app so new config takes effect cleanly
  const existing = getApps().find((a) => a.name === 'cadence-web');
  if (existing) {
    void deleteApp(existing).catch(() => {});
  }
  cachedHandles = null;
}

export function isFirebaseConfigured(): boolean {
  const cfg = loadFirebaseConfigOverride();
  return Boolean(cfg.apiKey && cfg.projectId && cfg.appId);
}

interface FirebaseHandles {
  app: FirebaseApp;
  auth: Auth;
  db: Firestore;
}

let cachedHandles: FirebaseHandles | null = null;

function getFirebaseHandles(): FirebaseHandles | null {
  if (!isFirebaseConfigured()) return null;
  if (cachedHandles) return cachedHandles;
  const cfg = loadFirebaseConfigOverride();
  const existing = getApps().find((a) => a.name === 'cadence-web');
  const app =
    existing ??
    initializeApp(
      {
        apiKey: cfg.apiKey,
        authDomain: cfg.authDomain || `${cfg.projectId}.firebaseapp.com`,
        projectId: cfg.projectId,
        storageBucket: cfg.storageBucket || `${cfg.projectId}.firebasestorage.app`,
        messagingSenderId: cfg.messagingSenderId || undefined,
        appId: cfg.appId,
      },
      'cadence-web',
    );
  const auth = getAuth(app);
  const db = getFirestore(app, CADENCE_FIRESTORE_DATABASE_ID);
  cachedHandles = { app, auth, db };
  return cachedHandles;
}

export function getCurrentGoogleUser(): GoogleUserSummary | null {
  const u = getFirebaseHandles()?.auth.currentUser;
  if (!u) return null;
  return {
    uid: u.uid,
    email: u.email,
    displayName: u.displayName,
  };
}

export function getCurrentAuthorIdentity(): AuthorIdentity | null {
  const u = getFirebaseHandles()?.auth.currentUser;
  if (!u) return null;
  const explicit = u.displayName?.trim();
  const emailPrefix = u.email?.split('@')[0]?.trim();
  return {
    uid: u.uid,
    displayName: (explicit || emailPrefix || 'Member').slice(0, 60),
  };
}

export function subscribeGoogleAuthState(
  callback: (user: GoogleUserSummary | null) => void,
): () => void {
  const handles = getFirebaseHandles();
  if (!handles) {
    callback(null);
    return () => {};
  }
  return onAuthStateChanged(handles.auth, (user: User | null) => {
    callback(
      user
        ? {
            uid: user.uid,
            email: user.email,
            displayName: user.displayName,
          }
        : null,
    );
  });
}

export async function signInWithGooglePopup(): Promise<GoogleUserSummary> {
  const handles = getFirebaseHandles();
  if (!handles) {
    throw new Error(
      'Firebase Web App configuration is missing. Open Web App Setup in Settings to add your Firebase Web apiKey and appId.',
    );
  }
  const provider = new GoogleAuthProvider();
  provider.setCustomParameters({ prompt: 'select_account' });
  const cred = await signInWithPopup(handles.auth, provider);
  return {
    uid: cred.user.uid,
    email: cred.user.email,
    displayName: cred.user.displayName,
  };
}

export async function signOutGoogleWeb(): Promise<void> {
  const handles = getFirebaseHandles();
  if (!handles) return;
  await signOut(handles.auth);
}

export function subscribeSharedProfilesSignals(onSignal: () => void): () => void {
  const handles = getFirebaseHandles();
  const uid = handles?.auth.currentUser?.uid;
  if (!handles || !uid) return () => {};

  const q = query(
    collection(handles.db, 'sharedProfiles'),
    where('memberUids', 'array-contains', uid),
  );
  return onSnapshot(
    q,
    (snap) => {
      if (!snap.metadata.hasPendingWrites) {
        onSignal();
      }
    },
    () => {
      // Suppress transient snapshot listener errors silently
    },
  );
}

const VALID_RULES: ScheduleRuleType[] = [
  'AFTER_COMPLETION',
  'DAILY_LOOP',
  'AFTER_DEPENDENCY',
  'MANUAL_ONLY',
  'SET_TIMES',
];

const VALID_ALERTS: AlertQuality[] = [
  'SILENT_NOTIFICATION',
  'STANDARD_NOTIFICATION',
  'ALARM',
];

const VALID_TOMB_TYPES: SyncEntityType[] = ['PROFILE', 'ROUTINE', 'TAG', 'EVENT_LOG'];

function omitUndefined<T extends Record<string, unknown>>(obj: T): Record<string, unknown> {
  const out: Record<string, unknown> = {};
  for (const [k, v] of Object.entries(obj)) {
    if (v !== undefined && v !== null) {
      out[k] = v;
    }
  }
  return out;
}

function asNumber(val: unknown, fallback: number): number {
  return typeof val === 'number' && Number.isFinite(val) ? val : fallback;
}

function asNullableNumber(val: unknown): number | null {
  return typeof val === 'number' && Number.isFinite(val) ? val : null;
}

function asNullableString(val: unknown): string | null {
  return typeof val === 'string' && val.trim().length > 0 ? val : null;
}

function parsePrivateProfileDoc(snap: DocumentSnapshot<DocumentData>): SyncProfileRecord | null {
  const data = snap.data();
  if (!data) return null;
  const syncUuid = (typeof data.syncUuid === 'string' && data.syncUuid.trim()) || snap.id;
  const name = typeof data.name === 'string' ? data.name.trim() : '';
  if (!name) return null;
  return {
    syncUuid,
    name,
    iconKey: typeof data.iconKey === 'string' ? data.iconKey : 'schedule',
    colorArgb: asNumber(data.colorArgb, DEFAULT_SAGE_COLOR_ARGB),
    packKey: asNullableString(data.packKey),
    createdAtMillis: asNumber(data.createdAtMillis, 0),
    updatedAtMillis: asNumber(data.updatedAtMillis, 0),
    isShared: false,
    ownerUid: null,
    inviteCode: null,
    memberUids: [],
    memberNames: {},
  };
}

function parseSharedProfileDoc(snap: DocumentSnapshot<DocumentData>): SyncProfileRecord | null {
  const data = snap.data();
  if (!data) return null;
  const syncUuid = (typeof data.syncUuid === 'string' && data.syncUuid.trim()) || snap.id;
  const name = typeof data.name === 'string' ? data.name.trim() : '';
  if (!name) return null;
  const memberUids = Array.isArray(data.memberUids)
    ? Array.from(new Set(data.memberUids.filter((x): x is string => typeof x === 'string')))
    : [];
  const memberNames: Record<string, string> = {};
  if (data.memberNames && typeof data.memberNames === 'object') {
    for (const [k, v] of Object.entries(data.memberNames as Record<string, unknown>)) {
      if (k.trim() && typeof v === 'string' && v.trim()) {
        memberNames[k] = v;
      }
    }
  }
  return {
    syncUuid,
    name,
    iconKey: typeof data.iconKey === 'string' ? data.iconKey : 'schedule',
    colorArgb: asNumber(data.colorArgb, DEFAULT_SAGE_COLOR_ARGB),
    packKey: asNullableString(data.packKey),
    createdAtMillis: asNumber(data.createdAtMillis, 0),
    updatedAtMillis: asNumber(data.updatedAtMillis, 0),
    isShared: true,
    ownerUid: asNullableString(data.ownerUid),
    inviteCode: asNullableString(data.inviteCode),
    inviteExpiresAtMillis:
      typeof data.inviteExpiresAtMillis === 'number' ? data.inviteExpiresAtMillis : null,
    memberUids,
    memberNames,
  };
}

function parseTagDoc(snap: DocumentSnapshot<DocumentData>): SyncTagRecord | null {
  const data = snap.data();
  if (!data) return null;
  const syncUuid = (typeof data.syncUuid === 'string' && data.syncUuid.trim()) || snap.id;
  const profileSyncUuid = asNullableString(data.profileSyncUuid);
  const name = asNullableString(data.name);
  if (!profileSyncUuid || !name) return null;
  return {
    syncUuid,
    profileSyncUuid,
    name,
    colorArgb: asNumber(data.colorArgb, DEFAULT_SAGE_COLOR_ARGB),
    iconKey: typeof data.iconKey === 'string' ? data.iconKey : 'label',
    updatedAtMillis: asNumber(data.updatedAtMillis, 0),
  };
}

function parseRoutineDoc(snap: DocumentSnapshot<DocumentData>): SyncRoutineRecord | null {
  const data = snap.data();
  if (!data) return null;
  const syncUuid = (typeof data.syncUuid === 'string' && data.syncUuid.trim()) || snap.id;
  const profileSyncUuid = asNullableString(data.profileSyncUuid);
  const name = asNullableString(data.name);
  if (!profileSyncUuid || !name) return null;
  const ruleType = VALID_RULES.includes(data.ruleType as ScheduleRuleType)
    ? (data.ruleType as ScheduleRuleType)
    : 'AFTER_COMPLETION';
  const alertQuality = VALID_ALERTS.includes(data.alertQuality as AlertQuality)
    ? (data.alertQuality as AlertQuality)
    : 'STANDARD_NOTIFICATION';
  const tagSyncUuids = Array.isArray(data.tagSyncUuids)
    ? data.tagSyncUuids.filter((x): x is string => typeof x === 'string')
    : [];
  // A schedule that's missing or unreadable leaves the routine as On-Demand.
  const setTimes = sanitizeSetTimes(data.setTimes);
  return {
    syncUuid,
    profileSyncUuid,
    name,
    notes: typeof data.notes === 'string' ? data.notes : '',
    iconKey: typeof data.iconKey === 'string' ? data.iconKey : 'schedule',
    colorArgb: asNumber(data.colorArgb, DEFAULT_SAGE_COLOR_ARGB),
    ruleType: ruleType === 'SET_TIMES' && !setTimes ? 'MANUAL_ONLY' : ruleType,
    setTimes,
    intervalMinutes: Math.max(1, asNumber(data.intervalMinutes, 180)),
    loopWindowStartMinutes: Math.max(0, Math.min(1439, asNumber(data.loopWindowStartMinutes, 7 * 60))),
    loopWindowEndMinutes: Math.max(0, Math.min(1439, asNumber(data.loopWindowEndMinutes, 21 * 60))),
    dependsOnSyncUuid: asNullableString(data.dependsOnSyncUuid),
    dependencyDelayMinutes: Math.max(0, asNumber(data.dependencyDelayMinutes, 0)),
    reminderEnabled: typeof data.reminderEnabled === 'boolean' ? data.reminderEnabled : true,
    alertQuality,
    reminderOffsetMinutes: Math.max(0, asNumber(data.reminderOffsetMinutes, 0)),
    customReminderText: typeof data.customReminderText === 'string' ? data.customReminderText : '',
    isActive: typeof data.active === 'boolean' ? data.active : true,
    nextDueAtMillis: asNullableNumber(data.nextDueAtMillis),
    lastLoggedAtMillis: asNullableNumber(data.lastLoggedAtMillis),
    snoozedUntilMillis: asNullableNumber(data.snoozedUntilMillis),
    tagSyncUuids,
    createdAtMillis: asNumber(data.createdAtMillis, 0),
    updatedAtMillis: asNumber(data.updatedAtMillis, 0),
  };
}

function parseEventLogDoc(snap: DocumentSnapshot<DocumentData>): SyncEventLogRecord | null {
  const data = snap.data();
  if (!data) return null;
  const syncUuid = (typeof data.syncUuid === 'string' && data.syncUuid.trim()) || snap.id;
  const profileSyncUuid = asNullableString(data.profileSyncUuid);
  if (!profileSyncUuid) return null;
  return {
    syncUuid,
    profileSyncUuid,
    routineSyncUuid: asNullableString(data.routineSyncUuid),
    routineNameSnapshot: asNullableString(data.routineNameSnapshot) ?? 'Routine',
    routineIconSnapshot: asNullableString(data.routineIconSnapshot) ?? 'schedule',
    routineColorArgb: asNumber(data.routineColorArgb, DEFAULT_SAGE_COLOR_ARGB),
    loggedAtMillis: asNumber(data.loggedAtMillis, 0),
    elapsedSincePreviousMillis: asNullableNumber(data.elapsedSincePreviousMillis),
    triggeredByRoutineName: asNullableString(data.triggeredByRoutineName),
    triggeredDownstreamNames:
      typeof data.triggeredDownstreamNames === 'string' ? data.triggeredDownstreamNames : '',
    tagSyncUuidsCsv: typeof data.tagSyncUuidsCsv === 'string' ? data.tagSyncUuidsCsv : '',
    note: typeof data.note === 'string' ? data.note : '',
    loggedByUid: asNullableString(data.loggedByUid),
    loggedByName: asNullableString(data.loggedByName),
    updatedAtMillis: asNumber(data.updatedAtMillis, 0),
  };
}

function parseTombstoneDoc(snap: DocumentSnapshot<DocumentData>): SyncTombstoneRecord | null {
  const data = snap.data();
  if (!data) return null;
  const syncUuid = (typeof data.syncUuid === 'string' && data.syncUuid.trim()) || snap.id;
  const entityType = data.entityType as SyncEntityType;
  if (!VALID_TOMB_TYPES.includes(entityType)) return null;
  return {
    syncUuid,
    entityType,
    deletedAtMillis: asNumber(data.deletedAtMillis, 0),
  };
}

function requireSignedIn(): { db: Firestore; uid: string; displayName: string } {
  const handles = getFirebaseHandles();
  const user = handles?.auth.currentUser;
  if (!handles || !user?.uid) {
    throw new Error('Please sign in with Google before syncing with Google Cloud.');
  }
  const explicit = user.displayName?.trim();
  const prefix = user.email?.split('@')[0]?.trim();
  return {
    db: handles.db,
    uid: user.uid,
    displayName: (explicit || prefix || 'Member').slice(0, 60),
  };
}

export async function pullGoogleCloudSnapshot(): Promise<CadenceSyncSnapshot> {
  const { db, uid } = requireSignedIn();
  const userDoc = doc(db, 'users', uid);

  const [profilesSnap, tagsSnap, routinesSnap, logsSnap, tombsSnap, sharedSnap] =
    await Promise.all([
      getDocs(collection(userDoc, 'profiles')),
      getDocs(collection(userDoc, 'tags')),
      getDocs(collection(userDoc, 'routines')),
      getDocs(collection(userDoc, 'eventLogs')),
      getDocs(collection(userDoc, 'tombstones')),
      getDocs(query(collection(db, 'sharedProfiles'), where('memberUids', 'array-contains', uid))),
    ]);

  const privateProfiles = profilesSnap.docs
    .map(parsePrivateProfileDoc)
    .filter((x): x is SyncProfileRecord => x != null);
  const sharedProfiles: SyncProfileRecord[] = [];
  const sharedUuids = new Set<string>();
  const tags = tagsSnap.docs.map(parseTagDoc).filter((x): x is SyncTagRecord => x != null);
  const routines = routinesSnap.docs
    .map(parseRoutineDoc)
    .filter((x): x is SyncRoutineRecord => x != null);
  const eventLogs = logsSnap.docs
    .map(parseEventLogDoc)
    .filter((x): x is SyncEventLogRecord => x != null);
  const tombstones = tombsSnap.docs
    .map(parseTombstoneDoc)
    .filter((x): x is SyncTombstoneRecord => x != null);

  for (const spDoc of sharedSnap.docs) {
    const parsed = parseSharedProfileDoc(spDoc);
    if (!parsed) continue;
    sharedProfiles.push(parsed);
    sharedUuids.add(parsed.syncUuid);
    const [spTags, spRoutines, spLogs, spTombs] = await Promise.all([
      getDocs(collection(spDoc.ref, 'tags')),
      getDocs(collection(spDoc.ref, 'routines')),
      getDocs(collection(spDoc.ref, 'eventLogs')),
      getDocs(collection(spDoc.ref, 'tombstones')),
    ]);
    spTags.docs.forEach((d) => {
      const t = parseTagDoc(d);
      if (t) tags.push(t);
    });
    spRoutines.docs.forEach((d) => {
      const r = parseRoutineDoc(d);
      if (r) routines.push(r);
    });
    spLogs.docs.forEach((d) => {
      const l = parseEventLogDoc(d);
      if (l) eventLogs.push(l);
    });
    spTombs.docs.forEach((d) => {
      const tb = parseTombstoneDoc(d);
      if (tb) tombstones.push(tb);
    });
  }

  return {
    schemaVersion: CURRENT_BACKUP_SCHEMA_VERSION,
    exportedAtMillis: Date.now(),
    deviceId: '',
    settings: null,
    profiles: [...sharedProfiles, ...privateProfiles.filter((p) => !sharedUuids.has(p.syncUuid))],
    tags,
    routines,
    eventLogs,
    tombstones,
  };
}

export async function pushMergedGoogleCloudSnapshot(
  localSnapshot: CadenceSyncSnapshot,
  remoteSnapshot: CadenceSyncSnapshot,
): Promise<number> {
  const { db, uid, displayName } = requireSignedIn();
  const userDoc = doc(db, 'users', uid);
  let pushedCount = 0;

  const sharedProfilesByUuid = new Map(
    localSnapshot.profiles.filter((p) => p.isShared).map((p) => [p.syncUuid, p]),
  );

  // 1. Profiles
  const remoteProfiles = new Map(remoteSnapshot.profiles.map((p) => [p.syncUuid, p]));
  for (const p of localSnapshot.profiles) {
    const remote = remoteProfiles.get(p.syncUuid);
    if (remote && p.updatedAtMillis <= remote.updatedAtMillis) continue;
    const cleanName = p.name.trim().slice(0, 120) || 'Profile';
    const cleanIcon = p.iconKey.trim().slice(0, 64) || 'schedule';

    if (p.isShared) {
      const sharedRef = doc(db, 'sharedProfiles', p.syncUuid);
      const owner = p.ownerUid?.trim() || uid;
      const members = Array.from(new Set([...p.memberUids, uid, owner])).slice(0, 20);
      const memberNames = { ...p.memberNames, [uid]: displayName };
      const packKey = p.packKey?.trim().slice(0, 64) || undefined;
      if (!remote || !remote.isShared) {
        // Recreating a missing shared profile: no invite until the owner creates one.
        await setDoc(
          sharedRef,
          omitUndefined({
            syncUuid: p.syncUuid,
            ownerUid: owner,
            inviteCode: '',
            memberUids: members,
            memberNames,
            name: cleanName,
            iconKey: cleanIcon,
            colorArgb: p.colorArgb,
            packKey,
            createdAtMillis: Math.max(0, p.createdAtMillis),
            updatedAtMillis: Math.max(0, p.updatedAtMillis),
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          }),
        );
      } else {
        // Members and the invite code are managed by joining, leaving, and the owner's
        // invite actions. Sending this device's copies here could undo someone else's join
        // or bring back a used code, so only details and this person's name are sent.
        const updatePayload: UpdateData<DocumentData> = {
          name: cleanName,
          iconKey: cleanIcon,
          colorArgb: p.colorArgb,
          packKey: packKey ?? deleteField(),
          [`memberNames.${uid}`]: displayName,
          updatedAtMillis: Math.max(0, p.updatedAtMillis),
          updatedAt: serverTimestamp(),
        };
        await updateDoc(sharedRef, updatePayload);
      }
    } else {
      const ref = doc(collection(userDoc, 'profiles'), p.syncUuid);
      const packKey = p.packKey?.trim().slice(0, 64) || undefined;
      if (!remote) {
        await setDoc(
          ref,
          omitUndefined({
            userId: uid,
            syncUuid: p.syncUuid,
            name: cleanName,
            iconKey: cleanIcon,
            colorArgb: p.colorArgb,
            packKey,
            createdAtMillis: Math.max(0, p.createdAtMillis),
            updatedAtMillis: Math.max(0, p.updatedAtMillis),
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          }),
        );
      } else {
        await updateDoc(ref, {
          name: cleanName,
          iconKey: cleanIcon,
          colorArgb: p.colorArgb,
          packKey: packKey ?? deleteField(),
          updatedAtMillis: Math.max(0, p.updatedAtMillis),
          updatedAt: serverTimestamp(),
        });
      }
    }
    pushedCount++;
  }

  // 2. Tags
  const remoteTags = new Map(remoteSnapshot.tags.map((t) => [t.syncUuid, t]));
  for (const t of localSnapshot.tags) {
    const remote = remoteTags.get(t.syncUuid);
    if (remote && t.updatedAtMillis <= remote.updatedAtMillis) continue;
    const sharedProfile = sharedProfilesByUuid.get(t.profileSyncUuid);
    const ref = sharedProfile
      ? doc(collection(doc(db, 'sharedProfiles', sharedProfile.syncUuid), 'tags'), t.syncUuid)
      : doc(collection(userDoc, 'tags'), t.syncUuid);
    const cleanName = t.name.trim().slice(0, 120) || 'Tag';
    const cleanIcon = t.iconKey.trim().slice(0, 64) || 'label';

    if (sharedProfile) {
      const members = Array.from(new Set([...sharedProfile.memberUids, uid])).slice(0, 20);
      if (!remote) {
        await setDoc(ref, {
          syncUuid: t.syncUuid,
          profileSyncUuid: t.profileSyncUuid,
          updatedByUid: uid,
          memberUids: members,
          name: cleanName,
          colorArgb: t.colorArgb,
          iconKey: cleanIcon,
          updatedAtMillis: Math.max(0, t.updatedAtMillis),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      } else {
        await updateDoc(ref, {
          updatedByUid: uid,
          memberUids: members,
          name: cleanName,
          colorArgb: t.colorArgb,
          iconKey: cleanIcon,
          updatedAtMillis: Math.max(0, t.updatedAtMillis),
          updatedAt: serverTimestamp(),
        });
      }
    } else if (!remote) {
      await setDoc(ref, {
        userId: uid,
        syncUuid: t.syncUuid,
        profileSyncUuid: t.profileSyncUuid,
        name: cleanName,
        colorArgb: t.colorArgb,
        iconKey: cleanIcon,
        updatedAtMillis: Math.max(0, t.updatedAtMillis),
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      });
    } else {
      await updateDoc(ref, {
        profileSyncUuid: t.profileSyncUuid,
        name: cleanName,
        colorArgb: t.colorArgb,
        iconKey: cleanIcon,
        updatedAtMillis: Math.max(0, t.updatedAtMillis),
        updatedAt: serverTimestamp(),
      });
    }
    pushedCount++;
  }

  // 3. Routines
  const remoteRoutines = new Map(remoteSnapshot.routines.map((r) => [r.syncUuid, r]));
  for (const r of localSnapshot.routines) {
    const remote = remoteRoutines.get(r.syncUuid);
    if (remote && r.updatedAtMillis <= remote.updatedAtMillis) continue;
    const sharedProfile = sharedProfilesByUuid.get(r.profileSyncUuid);
    const ref = sharedProfile
      ? doc(collection(doc(db, 'sharedProfiles', sharedProfile.syncUuid), 'routines'), r.syncUuid)
      : doc(collection(userDoc, 'routines'), r.syncUuid);

    const cleanName = r.name.trim().slice(0, 160) || 'Routine';
    const cleanNotes = r.notes.slice(0, 2000);
    const cleanIcon = r.iconKey.trim().slice(0, 64) || 'schedule';
    const cleanReminderText = r.customReminderText.slice(0, 500);
    const boundedTags = r.tagSyncUuids.slice(0, 25);
    const dependsOn = r.dependsOnSyncUuid?.trim() || undefined;

    if (sharedProfile) {
      const members = Array.from(new Set([...sharedProfile.memberUids, uid])).slice(0, 20);
      if (!remote) {
        await setDoc(
          ref,
          omitUndefined({
            syncUuid: r.syncUuid,
            profileSyncUuid: r.profileSyncUuid,
            updatedByUid: uid,
            memberUids: members,
            name: cleanName,
            notes: cleanNotes,
            iconKey: cleanIcon,
            colorArgb: r.colorArgb,
            ruleType: r.ruleType,
            // Only SET_TIMES routines carry the key, so other routines still sync under older rules.
            ...(r.ruleType === 'SET_TIMES' && r.setTimes ? { setTimes: r.setTimes } : {}),
            intervalMinutes: Math.max(1, Math.min(525600, r.intervalMinutes)),
            loopWindowStartMinutes: Math.max(0, Math.min(1439, r.loopWindowStartMinutes)),
            loopWindowEndMinutes: Math.max(0, Math.min(1439, r.loopWindowEndMinutes)),
            dependsOnSyncUuid: dependsOn,
            dependencyDelayMinutes: Math.max(0, Math.min(525600, r.dependencyDelayMinutes)),
            reminderEnabled: r.reminderEnabled,
            alertQuality: r.alertQuality,
            reminderOffsetMinutes: Math.max(0, Math.min(1440, r.reminderOffsetMinutes)),
            customReminderText: cleanReminderText,
            active: r.isActive,
            nextDueAtMillis: r.nextDueAtMillis ?? undefined,
            lastLoggedAtMillis: r.lastLoggedAtMillis ?? undefined,
            snoozedUntilMillis: r.snoozedUntilMillis ?? undefined,
            tagSyncUuids: boundedTags,
            createdAtMillis: Math.max(0, r.createdAtMillis),
            updatedAtMillis: Math.max(0, r.updatedAtMillis),
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          }),
        );
      } else {
        await updateDoc(ref, {
          updatedByUid: uid,
          memberUids: members,
          name: cleanName,
          notes: cleanNotes,
          iconKey: cleanIcon,
          colorArgb: r.colorArgb,
          ruleType: r.ruleType,
          // Only SET_TIMES routines carry the key, so other routines still sync under older rules.
          ...(r.ruleType === 'SET_TIMES' && r.setTimes ? { setTimes: r.setTimes } : {}),
          intervalMinutes: Math.max(1, Math.min(525600, r.intervalMinutes)),
          loopWindowStartMinutes: Math.max(0, Math.min(1439, r.loopWindowStartMinutes)),
          loopWindowEndMinutes: Math.max(0, Math.min(1439, r.loopWindowEndMinutes)),
          dependsOnSyncUuid: dependsOn ?? deleteField(),
          dependencyDelayMinutes: Math.max(0, Math.min(525600, r.dependencyDelayMinutes)),
          reminderEnabled: r.reminderEnabled,
          alertQuality: r.alertQuality,
          reminderOffsetMinutes: Math.max(0, Math.min(1440, r.reminderOffsetMinutes)),
          customReminderText: cleanReminderText,
          active: r.isActive,
          nextDueAtMillis: r.nextDueAtMillis ?? deleteField(),
          lastLoggedAtMillis: r.lastLoggedAtMillis ?? deleteField(),
          snoozedUntilMillis: r.snoozedUntilMillis ?? deleteField(),
          tagSyncUuids: boundedTags,
          updatedAtMillis: Math.max(0, r.updatedAtMillis),
          updatedAt: serverTimestamp(),
        });
      }
    } else if (!remote) {
      await setDoc(
        ref,
        omitUndefined({
          userId: uid,
          syncUuid: r.syncUuid,
          profileSyncUuid: r.profileSyncUuid,
          name: cleanName,
          notes: cleanNotes,
          iconKey: cleanIcon,
          colorArgb: r.colorArgb,
          ruleType: r.ruleType,
          // Only SET_TIMES routines carry the key, so other routines still sync under older rules.
          ...(r.ruleType === 'SET_TIMES' && r.setTimes ? { setTimes: r.setTimes } : {}),
          intervalMinutes: Math.max(1, Math.min(525600, r.intervalMinutes)),
          loopWindowStartMinutes: Math.max(0, Math.min(1439, r.loopWindowStartMinutes)),
          loopWindowEndMinutes: Math.max(0, Math.min(1439, r.loopWindowEndMinutes)),
          dependsOnSyncUuid: dependsOn,
          dependencyDelayMinutes: Math.max(0, Math.min(525600, r.dependencyDelayMinutes)),
          reminderEnabled: r.reminderEnabled,
          alertQuality: r.alertQuality,
          reminderOffsetMinutes: Math.max(0, Math.min(1440, r.reminderOffsetMinutes)),
          customReminderText: cleanReminderText,
          active: r.isActive,
          nextDueAtMillis: r.nextDueAtMillis ?? undefined,
          lastLoggedAtMillis: r.lastLoggedAtMillis ?? undefined,
          snoozedUntilMillis: r.snoozedUntilMillis ?? undefined,
          tagSyncUuids: boundedTags,
          createdAtMillis: Math.max(0, r.createdAtMillis),
          updatedAtMillis: Math.max(0, r.updatedAtMillis),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        }),
      );
    } else {
      await updateDoc(ref, {
        profileSyncUuid: r.profileSyncUuid,
        name: cleanName,
        notes: cleanNotes,
        iconKey: cleanIcon,
        colorArgb: r.colorArgb,
        ruleType: r.ruleType,
        // Only SET_TIMES routines carry the key, so other routines still sync under older rules.
        ...(r.ruleType === 'SET_TIMES' && r.setTimes ? { setTimes: r.setTimes } : {}),
        intervalMinutes: Math.max(1, Math.min(525600, r.intervalMinutes)),
        loopWindowStartMinutes: Math.max(0, Math.min(1439, r.loopWindowStartMinutes)),
        loopWindowEndMinutes: Math.max(0, Math.min(1439, r.loopWindowEndMinutes)),
        dependsOnSyncUuid: dependsOn ?? deleteField(),
        dependencyDelayMinutes: Math.max(0, Math.min(525600, r.dependencyDelayMinutes)),
        reminderEnabled: r.reminderEnabled,
        alertQuality: r.alertQuality,
        reminderOffsetMinutes: Math.max(0, Math.min(1440, r.reminderOffsetMinutes)),
        customReminderText: cleanReminderText,
        active: r.isActive,
        nextDueAtMillis: r.nextDueAtMillis ?? deleteField(),
        lastLoggedAtMillis: r.lastLoggedAtMillis ?? deleteField(),
        snoozedUntilMillis: r.snoozedUntilMillis ?? deleteField(),
        tagSyncUuids: boundedTags,
        updatedAtMillis: Math.max(0, r.updatedAtMillis),
        updatedAt: serverTimestamp(),
      });
    }
    pushedCount++;
  }

  // 4. Event Logs
  const remoteLogs = new Map(remoteSnapshot.eventLogs.map((l) => [l.syncUuid, l]));
  for (const l of localSnapshot.eventLogs) {
    const remote = remoteLogs.get(l.syncUuid);
    if (remote && l.updatedAtMillis <= remote.updatedAtMillis) continue;
    const sharedProfile = sharedProfilesByUuid.get(l.profileSyncUuid);
    const ref = sharedProfile
      ? doc(collection(doc(db, 'sharedProfiles', sharedProfile.syncUuid), 'eventLogs'), l.syncUuid)
      : doc(collection(userDoc, 'eventLogs'), l.syncUuid);

    const cleanName = l.routineNameSnapshot.trim().slice(0, 160) || 'Routine';
    const cleanIcon = l.routineIconSnapshot.trim().slice(0, 64) || 'schedule';

    if (sharedProfile) {
      const members = Array.from(new Set([...sharedProfile.memberUids, uid])).slice(0, 20);
      const authorName = l.loggedByName?.trim().slice(0, 120) || displayName;
      if (!remote) {
        await setDoc(
          ref,
          omitUndefined({
            syncUuid: l.syncUuid,
            profileSyncUuid: l.profileSyncUuid,
            memberUids: members,
            routineSyncUuid: l.routineSyncUuid?.trim() || undefined,
            routineNameSnapshot: cleanName,
            routineIconSnapshot: cleanIcon,
            routineColorArgb: l.routineColorArgb,
            loggedAtMillis: Math.max(0, l.loggedAtMillis),
            elapsedSincePreviousMillis:
              l.elapsedSincePreviousMillis != null
                ? Math.max(0, l.elapsedSincePreviousMillis)
                : undefined,
            triggeredByRoutineName: l.triggeredByRoutineName?.slice(0, 160) || undefined,
            triggeredDownstreamNames: l.triggeredDownstreamNames.slice(0, 1000),
            tagSyncUuidsCsv: l.tagSyncUuidsCsv.slice(0, 2000),
            note: l.note.slice(0, 2000),
            loggedByUid: uid,
            loggedByName: authorName,
            updatedAtMillis: Math.max(0, l.updatedAtMillis),
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp(),
          }),
        );
      } else {
        await updateDoc(ref, {
          memberUids: members,
          routineSyncUuid: l.routineSyncUuid?.trim() || deleteField(),
          routineNameSnapshot: cleanName,
          routineIconSnapshot: cleanIcon,
          routineColorArgb: l.routineColorArgb,
          loggedAtMillis: Math.max(0, l.loggedAtMillis),
          elapsedSincePreviousMillis:
            l.elapsedSincePreviousMillis != null
              ? Math.max(0, l.elapsedSincePreviousMillis)
              : deleteField(),
          triggeredByRoutineName: l.triggeredByRoutineName?.slice(0, 160) || deleteField(),
          triggeredDownstreamNames: l.triggeredDownstreamNames.slice(0, 1000),
          tagSyncUuidsCsv: l.tagSyncUuidsCsv.slice(0, 2000),
          note: l.note.slice(0, 2000),
          loggedByName: remote.loggedByName || authorName,
          updatedAtMillis: Math.max(0, l.updatedAtMillis),
          updatedAt: serverTimestamp(),
        });
      }
    } else if (!remote) {
      await setDoc(
        ref,
        omitUndefined({
          userId: uid,
          syncUuid: l.syncUuid,
          profileSyncUuid: l.profileSyncUuid,
          routineSyncUuid: l.routineSyncUuid?.trim() || undefined,
          routineNameSnapshot: cleanName,
          routineIconSnapshot: cleanIcon,
          routineColorArgb: l.routineColorArgb,
          loggedAtMillis: Math.max(0, l.loggedAtMillis),
          elapsedSincePreviousMillis:
            l.elapsedSincePreviousMillis != null
              ? Math.max(0, l.elapsedSincePreviousMillis)
              : undefined,
          triggeredByRoutineName: l.triggeredByRoutineName?.slice(0, 160) || undefined,
          triggeredDownstreamNames: l.triggeredDownstreamNames.slice(0, 1000),
          tagSyncUuidsCsv: l.tagSyncUuidsCsv.slice(0, 2000),
          note: l.note.slice(0, 2000),
          loggedByUid: l.loggedByUid?.trim() || undefined,
          loggedByName: l.loggedByName?.trim().slice(0, 120) || undefined,
          updatedAtMillis: Math.max(0, l.updatedAtMillis),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        }),
      );
    } else {
      await updateDoc(ref, {
        profileSyncUuid: l.profileSyncUuid,
        routineSyncUuid: l.routineSyncUuid?.trim() || deleteField(),
        routineNameSnapshot: cleanName,
        routineIconSnapshot: cleanIcon,
        routineColorArgb: l.routineColorArgb,
        loggedAtMillis: Math.max(0, l.loggedAtMillis),
        elapsedSincePreviousMillis:
          l.elapsedSincePreviousMillis != null
            ? Math.max(0, l.elapsedSincePreviousMillis)
            : deleteField(),
        triggeredByRoutineName: l.triggeredByRoutineName?.slice(0, 160) || deleteField(),
        triggeredDownstreamNames: l.triggeredDownstreamNames.slice(0, 1000),
        tagSyncUuidsCsv: l.tagSyncUuidsCsv.slice(0, 2000),
        note: l.note.slice(0, 2000),
        loggedByUid: l.loggedByUid?.trim() || deleteField(),
        loggedByName: l.loggedByName?.trim().slice(0, 120) || deleteField(),
        updatedAtMillis: Math.max(0, l.updatedAtMillis),
        updatedAt: serverTimestamp(),
      });
    }
    pushedCount++;
  }

  // 5. Tombstones & remote deletions
  const sharedProfileOfRemoteEntity = new Map<string, string>();
  remoteSnapshot.tags
    .filter((t) => sharedProfilesByUuid.has(t.profileSyncUuid))
    .forEach((t) => sharedProfileOfRemoteEntity.set(t.syncUuid, t.profileSyncUuid));
  remoteSnapshot.routines
    .filter((r) => sharedProfilesByUuid.has(r.profileSyncUuid))
    .forEach((r) => sharedProfileOfRemoteEntity.set(r.syncUuid, r.profileSyncUuid));
  remoteSnapshot.eventLogs
    .filter((l) => sharedProfilesByUuid.has(l.profileSyncUuid))
    .forEach((l) => sharedProfileOfRemoteEntity.set(l.syncUuid, l.profileSyncUuid));

  const colMap: Record<SyncEntityType, string> = {
    PROFILE: 'profiles',
    ROUTINE: 'routines',
    TAG: 'tags',
    EVENT_LOG: 'eventLogs',
  };

  const remoteTombs = new Map(remoteSnapshot.tombstones.map((t) => [t.syncUuid, t]));
  for (const t of localSnapshot.tombstones) {
    const existingTomb = remoteTombs.get(t.syncUuid);
    if (existingTomb && t.deletedAtMillis <= existingTomb.deletedAtMillis) continue;
    const colName = colMap[t.entityType];
    const sharedParentUuid =
      t.entityType === 'PROFILE' ? undefined : sharedProfileOfRemoteEntity.get(t.syncUuid);

    if (sharedParentUuid) {
      const sharedDoc = doc(db, 'sharedProfiles', sharedParentUuid);
      const sp = sharedProfilesByUuid.get(sharedParentUuid);
      const members = Array.from(new Set([...(sp?.memberUids ?? []), uid])).slice(0, 20);
      const tombRef = doc(collection(sharedDoc, 'tombstones'), t.syncUuid);
      if (!existingTomb) {
        await setDoc(tombRef, {
          syncUuid: t.syncUuid,
          entityType: t.entityType,
          deletedByUid: uid,
          memberUids: members,
          deletedAtMillis: Math.max(0, t.deletedAtMillis),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      } else {
        await updateDoc(tombRef, {
          deletedByUid: uid,
          memberUids: members,
          deletedAtMillis: Math.max(0, t.deletedAtMillis),
          updatedAt: serverTimestamp(),
        });
      }
      await deleteDoc(doc(collection(sharedDoc, colName), t.syncUuid));
    } else {
      const tombRef = doc(collection(userDoc, 'tombstones'), t.syncUuid);
      if (!existingTomb) {
        await setDoc(tombRef, {
          userId: uid,
          syncUuid: t.syncUuid,
          entityType: t.entityType,
          deletedAtMillis: Math.max(0, t.deletedAtMillis),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp(),
        });
      } else {
        await updateDoc(tombRef, {
          deletedAtMillis: Math.max(0, t.deletedAtMillis),
          updatedAt: serverTimestamp(),
        });
      }

      if (t.entityType === 'PROFILE') {
        const sharedDel = remoteProfiles.get(t.syncUuid);
        if (sharedDel && sharedDel.isShared && sharedDel.ownerUid === uid) {
          if (sharedDel.inviteCode) {
            try {
              await deleteDoc(doc(db, 'profileInvites', sharedDel.inviteCode));
            } catch {
              // Ignore missing invite cleanup
            }
          }
          await deleteDoc(doc(db, 'sharedProfiles', t.syncUuid));
        } else {
          await deleteDoc(doc(collection(userDoc, colName), t.syncUuid));
        }
      } else {
        await deleteDoc(doc(collection(userDoc, colName), t.syncUuid));
      }
    }
    pushedCount++;
  }

  if (pushedCount > 0 && sharedProfilesByUuid.size > 0) {
    for (const spUuid of sharedProfilesByUuid.keys()) {
      const touched =
        localSnapshot.tags.some((t) => t.profileSyncUuid === spUuid) ||
        localSnapshot.routines.some((r) => r.profileSyncUuid === spUuid) ||
        localSnapshot.eventLogs.some((l) => l.profileSyncUuid === spUuid);
      if (touched) {
        try {
          await updateDoc(doc(db, 'sharedProfiles', spUuid), {
            updatedAt: serverTimestamp(),
          });
        } catch {
          // Non-fatal signal bump
        }
      }
    }
  }

  return pushedCount;
}

export async function enableSharingForProfileRemote(
  profile: SyncProfileRecord,
  localSnapshot: CadenceSyncSnapshot,
  regenerateCode = false,
): Promise<SyncProfileRecord> {
  const { db, uid, displayName } = requireSignedIn();
  const now = Date.now();
  const cleanName = profile.name.trim().slice(0, 120) || 'Shared Profile';
  const cleanIcon = profile.iconKey.trim().slice(0, 64) || 'schedule';
  const packKey = profile.packKey?.trim().slice(0, 64) || undefined;
  const nextUpdatedMillis = Math.max(profile.updatedAtMillis, now);

  const sharedRef = doc(db, 'sharedProfiles', profile.syncUuid);
  const existingSharedDoc = await getDoc(sharedRef);
  const existing = existingSharedDoc.exists() ? parseSharedProfileDoc(existingSharedDoc) : null;
  const ownerUid = existing?.ownerUid || profile.ownerUid?.trim() || uid;
  const isOwner = ownerUid === uid;

  // Keep the current code while it still works; otherwise (or when asked) issue a new one.
  const currentCode = normalizeInviteCode(existing?.inviteCode ?? '');
  const currentStillValid =
    currentCode !== null && (existing?.inviteExpiresAtMillis ?? 0) > now;
  const issueNewCode = isOwner && (regenerateCode || !currentStillValid);
  const code = issueNewCode ? generateInviteCode() : currentCode;
  const expiresAtMillis = issueNewCode
    ? now + INVITE_LIFETIME_MILLIS
    : (existing?.inviteExpiresAtMillis ?? null);

  const memberUids = existing?.memberUids.length
    ? existing.memberUids
    : Array.from(new Set([ownerUid, uid]));
  const memberNames: Record<string, string> = { ...(existing?.memberNames ?? {}), [uid]: displayName };

  if (!existing) {
    await setDoc(
      sharedRef,
      omitUndefined({
        syncUuid: profile.syncUuid,
        ownerUid,
        inviteCode: code ?? '',
        inviteExpiresAtMillis: expiresAtMillis ?? undefined,
        memberUids,
        memberNames,
        name: cleanName,
        iconKey: cleanIcon,
        colorArgb: profile.colorArgb,
        packKey,
        createdAtMillis: Math.max(0, profile.createdAtMillis),
        updatedAtMillis: nextUpdatedMillis,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp(),
      }),
    );
  } else if (isOwner) {
    // Members aren't sent: joins happen on the server and this copy may be out of date.
    await updateDoc(sharedRef, {
      name: cleanName,
      iconKey: cleanIcon,
      colorArgb: profile.colorArgb,
      packKey: packKey ?? deleteField(),
      inviteCode: code ?? '',
      inviteExpiresAtMillis: expiresAtMillis ?? deleteField(),
      [`memberNames.${uid}`]: displayName,
      updatedAtMillis: nextUpdatedMillis,
      updatedAt: serverTimestamp(),
    });
  }

  if (issueNewCode && code) {
    if (currentCode && currentCode !== code) {
      try {
        await deleteDoc(doc(db, 'profileInvites', currentCode));
      } catch {
        // Already gone, or a pre-keycard invite: it can't be used either way.
      }
    }
    await setDoc(doc(db, 'profileInvites', code), {
      inviteCode: code,
      profileSyncUuid: profile.syncUuid,
      profileName: cleanName,
      ownerUid,
      ownerName: displayName,
      expiresAt: Timestamp.fromMillis(now + INVITE_LIFETIME_MILLIS),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    });
  }

  const updatedRecord: SyncProfileRecord = {
    ...profile,
    isShared: true,
    ownerUid,
    inviteCode: isOwner ? code : (existing?.inviteCode ?? null),
    inviteExpiresAtMillis: isOwner ? expiresAtMillis : (existing?.inviteExpiresAtMillis ?? null),
    memberUids,
    memberNames,
    updatedAtMillis: nextUpdatedMillis,
  };

  const profileOnlyLocal: CadenceSyncSnapshot = {
    schemaVersion: CURRENT_BACKUP_SCHEMA_VERSION,
    exportedAtMillis: now,
    deviceId: localSnapshot.deviceId,
    settings: null,
    profiles: [updatedRecord],
    tags: localSnapshot.tags.filter((t) => t.profileSyncUuid === profile.syncUuid),
    routines: localSnapshot.routines.filter((r) => r.profileSyncUuid === profile.syncUuid),
    eventLogs: localSnapshot.eventLogs.filter((l) => l.profileSyncUuid === profile.syncUuid),
    tombstones: [],
  };

  await pushMergedGoogleCloudSnapshot(profileOnlyLocal, {
    schemaVersion: CURRENT_BACKUP_SCHEMA_VERSION,
    exportedAtMillis: now,
    deviceId: '',
    settings: null,
    profiles: [updatedRecord],
    tags: [],
    routines: [],
    eventLogs: [],
    tombstones: [],
  });

  try {
    await deleteDoc(doc(db, 'users', uid, 'profiles', profile.syncUuid));
  } catch {
    // Ignore stale private profile delete
  }

  return updatedRecord;
}

export async function joinSharedProfileByCodeRemote(
  rawCode: string,
): Promise<SyncProfileRecord> {
  const { db, uid, displayName } = requireSignedIn();
  const parsed = parseInviteCode(rawCode);
  if (!parsed.ok) {
    throw new Error(parsed.reason === 'length' ? INVITE_CODE_LENGTH_MESSAGE : INVITE_CODE_TYPO_MESSAGE);
  }
  const code = parsed.code;

  const inviteRef = doc(db, 'profileInvites', code);
  const inviteSnap = await getDoc(inviteRef);
  const invite = inviteSnap.exists() ? inviteSnap.data() : null;
  if (!invite) {
    throw new Error('This code isn’t active. It may have been replaced by a newer one, so ask for a new code.');
  }
  if (typeof invite.usedByUid === 'string') {
    throw new Error(
      invite.usedByUid === uid
        ? 'You’ve already joined with this code.'
        : 'This code has already been used. Ask for a new one.',
    );
  }
  const expiresAt = invite.expiresAt instanceof Timestamp ? invite.expiresAt.toMillis() : 0;
  if (expiresAt <= Date.now()) {
    throw new Error('This code has expired. Ask for a new one.');
  }
  const profileSyncUuid = asNullableString(invite.profileSyncUuid);
  if (!profileSyncUuid) {
    throw new Error('This invite is missing its profile. Ask for a new code.');
  }

  // Add yourself and use the code up in one write: the rules require both together.
  const sharedRef = doc(db, 'sharedProfiles', profileSyncUuid);
  const batch = writeBatch(db);
  batch.update(sharedRef, {
    memberUids: arrayUnion(uid),
    [`memberNames.${uid}`]: displayName,
    inviteCode: '',
    updatedAt: serverTimestamp(),
  });
  batch.update(inviteRef, {
    usedByUid: uid,
    usedAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  });
  try {
    await described('join (batch)', inviteRef, () => batch.commit());
  } catch (err) {
    const denied = err instanceof Error && /permission/i.test(err.message);
    if (denied) {
      throw new Error('This code can’t be used anymore. Ask for a new one.');
    }
    throw err;
  }

  const sharedSnap = await getDoc(sharedRef);
  const profile = sharedSnap.exists() ? parseSharedProfileDoc(sharedSnap) : null;
  if (!profile) {
    throw new Error('Joined, but the shared profile couldn’t be read yet. Try syncing again.');
  }
  return profile;
}

export async function leaveSharedProfileRemote(profileSyncUuid: string): Promise<void> {
  const { db, uid } = requireSignedIn();
  const sharedRef = doc(db, 'sharedProfiles', profileSyncUuid);
  const snap = await getDoc(sharedRef);
  if (!snap.exists()) return;
  const parsed = parseSharedProfileDoc(snap);
  if (parsed && parsed.ownerUid !== uid && parsed.memberUids.includes(uid)) {
    const remainingMembers = parsed.memberUids.filter((m) => m !== uid);
    const remainingNames: Record<string, string> = {};
    Object.entries(parsed.memberNames).forEach(([k, v]) => {
      if (k !== uid) remainingNames[k] = v;
    });
    await updateDoc(sharedRef, {
      memberUids: remainingMembers,
      memberNames: remainingNames,
      updatedAt: serverTimestamp(),
    });
  }
}

export type CollectionRefAlias = CollectionReference<DocumentData>;
