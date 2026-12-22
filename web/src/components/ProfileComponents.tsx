import React, { useState } from 'react';
import {
  Check,
  ChevronDown,
  Copy,
  Edit3,
  LogOut,
  Plus,
  RefreshCw,
  Share2,
  Trash2,
  UserPlus,
  Users,
  X,
} from 'lucide-react';
import { FOCUS_PACKS } from '../models/focusPacks';
import { FocusPackKey, Profile, ProfileSummaryUi } from '../models/types';
import { TAG_PALETTE, argbToCssHex, argbWithAlpha } from '../utils/colorCodec';
import { RoutineIcon } from '../utils/routineIcons';
import { CategorizedIconPicker } from './CategorizedIconPicker';

/** "in 23 hours", "in 45 minutes", or "soon". */
function formatInviteExpiry(expiresAtMillis: number): string {
  const minutes = Math.round((expiresAtMillis - Date.now()) / 60000);
  if (minutes >= 90) return `in ${Math.round(minutes / 60)} hours`;
  if (minutes >= 2) return `in ${minutes} minutes`;
  return 'soon';
}

export const ActiveProfileChip: React.FC<{
  activeProfile: Profile | null;
  onClick: () => void;
}> = ({ activeProfile, onClick }) => {
  const colorArgb = activeProfile?.colorArgb ?? TAG_PALETTE[0].colorArgb;
  const hex = argbToCssHex(colorArgb);
  const memberCount = activeProfile?.memberUids.length ?? 0;

  return (
    <button
      type="button"
      onClick={onClick}
      aria-label="Manage Profiles"
      style={{
        display: 'inline-flex',
        alignItems: 'center',
        gap: 8,
        minHeight: 40,
        padding: '4px 12px 4px 6px',
        borderRadius: 'var(--r-pill)',
        border: `1.5px solid ${argbWithAlpha(colorArgb, 0.35)}`,
        background: 'var(--card-surface)',
        color: 'var(--on-surface)',
        fontWeight: 600,
        fontSize: 14,
      }}
    >
      <span
        style={{
          width: 28,
          height: 28,
          borderRadius: '50%',
          background: argbWithAlpha(colorArgb, 0.16),
          color: hex,
          display: 'inline-flex',
          alignItems: 'center',
          justifyContent: 'center',
        }}
      >
        <RoutineIcon iconKey={activeProfile?.iconKey ?? 'schedule'} size={16} />
      </span>
      <span>{activeProfile?.name ?? 'Personal'}</span>
      {activeProfile?.isShared && (
        <span
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: 3,
            fontSize: 12,
            padding: '2px 7px',
            borderRadius: 'var(--r-pill)',
            background: 'var(--primary-container)',
            color: 'var(--on-primary-container)',
          }}
        >
          <Users size={11} />
          {Math.max(1, memberCount)}
        </span>
      )}
      <ChevronDown size={15} color="var(--on-surface-variant)" />
    </button>
  );
};

export const ProfileQuickSwitcherStrip: React.FC<{
  profiles: ProfileSummaryUi[];
  activeProfileId: number | null;
  onSelectProfile: (id: number) => void;
  onOpenManager: () => void;
}> = ({ profiles, activeProfileId, onSelectProfile, onOpenManager }) => {
  if (profiles.length <= 1) return null;
  return (
    <div className="filter-strip" aria-label="Profiles switcher">
      {profiles.map(({ profile, dueCount }) => {
        const selected = profile.id === activeProfileId;
        const hex = argbToCssHex(profile.colorArgb);
        return (
          <button
            key={profile.id}
            type="button"
            onClick={() => onSelectProfile(profile.id)}
            className="tag-chip"
            style={{
              background: selected ? argbWithAlpha(profile.colorArgb, 0.18) : 'var(--card-surface)',
              borderColor: selected ? hex : 'var(--card-border)',
              color: selected ? hex : 'var(--on-surface)',
              minHeight: 38,
              padding: '4px 12px',
              flexShrink: 0,
            }}
          >
            <RoutineIcon iconKey={profile.iconKey} size={15} color={hex} />
            <span>{profile.name}</span>
            {profile.isShared && <Users size={12} />}
            {dueCount > 0 && (
              <span
                className="count-badge"
                style={{
                  background: 'var(--overdue-bg)',
                  color: 'var(--overdue-fg)',
                }}
              >
                {dueCount}
              </span>
            )}
          </button>
        );
      })}
      <button
        type="button"
        onClick={onOpenManager}
        className="tag-chip"
        style={{
          background: 'var(--surface-low)',
          borderColor: 'var(--outline-variant)',
          color: 'var(--on-surface-variant)',
          minHeight: 38,
          flexShrink: 0,
        }}
      >
        Manage
      </button>
    </div>
  );
};

export const ProfileEditorModal: React.FC<{
  existing: Profile | null;
  onDismiss: () => void;
  onSave: (name: string, iconKey: string, colorArgb: number, starterPack: FocusPackKey | null) => void;
}> = ({ existing, onDismiss, onSave }) => {
  const [name, setName] = useState(existing?.name ?? '');
  const [colorArgb, setColorArgb] = useState(existing?.colorArgb ?? TAG_PALETTE[0].colorArgb);
  const [iconKey, setIconKey] = useState(existing?.iconKey ?? 'schedule');
  const [starterPack, setStarterPack] = useState<FocusPackKey | null>(null);

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label={existing ? 'Edit Profile' : 'New Profile'}>
      <div className="modal-panel">
        <div className="row-between">
          <h3 className="font-display" style={{ fontSize: 20 }}>
            {existing ? 'Edit Profile' : 'New Profile'}
          </h3>
          <button type="button" className="icon-btn" onClick={onDismiss} aria-label="Close">
            <X size={20} />
          </button>
        </div>

        <div>
          <label className="field-label" htmlFor="profile-name-input">
            Profile name
          </label>
          <input
            id="profile-name-input"
            type="text"
            className="input-control"
            value={name}
            onChange={(e) => setName(e.target.value)}
            placeholder="e.g., Baby Leo, Parenting, Work"
            maxLength={120}
          />
        </div>

        {!existing && (
          <div>
            <label className="field-label" htmlFor="profile-starter-pack">
              Optional starter pack
            </label>
            <select
              id="profile-starter-pack"
              className="select-control"
              value={starterPack ?? ''}
              onChange={(e) => {
                const v = e.target.value as FocusPackKey | '';
                setStarterPack(v || null);
                if (v && !name.trim()) {
                  const pack = FOCUS_PACKS.find((p) => p.key === v);
                  if (pack) {
                    setName(pack.title);
                    setIconKey(pack.iconKey);
                    setColorArgb(TAG_PALETTE[pack.paletteIndex % TAG_PALETTE.length].colorArgb);
                  }
                }
              }}
            >
              <option value="">Empty custom profile</option>
              {FOCUS_PACKS.map((p) => (
                <option key={p.key} value={p.key}>
                  {p.title}
                </option>
              ))}
            </select>
          </div>
        )}

        <div>
          <span className="field-label">Color swatch</span>
          <div className="wrap-row">
            {TAG_PALETTE.map((swatch) => {
              const selected = swatch.colorArgb === colorArgb;
              return (
                <button
                  key={swatch.name}
                  type="button"
                  onClick={() => setColorArgb(swatch.colorArgb)}
                  title={swatch.name}
                  aria-label={`${swatch.name} swatch`}
                  style={{
                    width: 34,
                    height: 34,
                    borderRadius: '50%',
                    background: swatch.hex,
                    border: selected ? '3px solid var(--on-surface)' : '2px solid transparent',
                    display: 'inline-flex',
                    alignItems: 'center',
                    justifyContent: 'center',
                    color: '#fff',
                  }}
                >
                  {selected && <Check size={15} />}
                </button>
              );
            })}
          </div>
        </div>

        <CategorizedIconPicker
          selectedIconKey={iconKey}
          accentColorArgb={colorArgb}
          onSelectIcon={setIconKey}
        />

        <div className="row-between" style={{ justifyContent: 'flex-end', gap: 10 }}>
          <button type="button" className="btn btn-text" onClick={onDismiss}>
            Cancel
          </button>
          <button
            type="button"
            className="btn btn-primary"
            disabled={!name.trim() && !starterPack}
            onClick={() => onSave(name, iconKey, colorArgb, starterPack)}
          >
            {existing ? 'Save Profile' : 'Create Profile'}
          </button>
        </div>
      </div>
    </div>
  );
};

export const ShareProfileModal: React.FC<{
  profile: Profile;
  isGoogleSignedIn: boolean;
  currentUserUid: string | null;
  onDismiss: () => void;
  onEnableSharing: (regenerateCode: boolean) => Promise<void>;
  onLeaveSharedProfile: () => Promise<void>;
  onCopySuccess: (msg: string) => void;
}> = ({
  profile,
  isGoogleSignedIn,
  currentUserUid,
  onDismiss,
  onEnableSharing,
  onLeaveSharedProfile,
  onCopySuccess,
}) => {
  const [busy, setBusy] = useState(false);
  const isOwner = !profile.isShared || !profile.ownerUid || profile.ownerUid === currentUserUid;
  // A code is shown only while it can still be used; the rules enforce the same limits.
  const activeInvite =
    profile.inviteCode && (profile.inviteExpiresAtMillis ?? 0) > Date.now()
      ? { code: profile.inviteCode, expiresAtMillis: profile.inviteExpiresAtMillis ?? 0 }
      : null;
  const membersList = profile.memberUids.map((uid) => ({
    uid,
    name: profile.memberNames[uid] ?? 'Member',
    isOwner: uid === profile.ownerUid,
  }));

  const handleEnable = async (regen: boolean) => {
    setBusy(true);
    try {
      await onEnableSharing(regen);
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label={`Share ${profile.name}`}>
      <div className="modal-panel">
        <div className="row-between">
          <div>
            <h3 className="font-display" style={{ fontSize: 20 }}>
              Share {profile.name}
            </h3>
            <p className="muted-text" style={{ margin: '2px 0 0' }}>
              Collaborate with a partner or caregiver in real time
            </p>
          </div>
          <button type="button" className="icon-btn" onClick={onDismiss} aria-label="Close">
            <X size={20} />
          </button>
        </div>

        {!isGoogleSignedIn && (
          <div
            style={{
              background: 'var(--due-soon-bg)',
              color: 'var(--due-soon-fg)',
              padding: 12,
              borderRadius: 'var(--r-sm)',
              fontSize: 14,
              fontWeight: 600,
            }}
          >
            Sign in with Google in Settings before sharing profiles across devices.
          </div>
        )}

        {!profile.isShared ? (
          <div className="surface-low col-gap-12" style={{ padding: 14 }}>
            <p style={{ margin: 0, fontSize: 14 }}>
              Turn <strong>{profile.name}</strong> into a shared Cloud profile and get an invite code.
              Co-parents or caregivers can join from Android, iOS, or Web and log routines together. Each
              code works once and expires after 24 hours.
            </p>
            <button
              type="button"
              className="btn btn-primary"
              disabled={!isGoogleSignedIn || busy}
              onClick={() => handleEnable(false)}
            >
              <Share2 size={16} />
              {busy ? 'Enabling Sharing...' : 'Enable Shared Cloud Profile'}
            </button>
          </div>
        ) : (
          <div className="col-gap-12">
            <div className="surface-low col-gap-8" style={{ padding: 14 }}>
              <span className="field-label" style={{ marginBottom: 0 }}>
                Invite Code
              </span>
              {!isOwner ? (
                <span className="muted-text">
                  Only the owner can invite people. Ask them for a code.
                </span>
              ) : activeInvite ? (
                <>
                  <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                    <span
                      className="font-mono"
                      style={{ fontSize: 24, fontWeight: 600, letterSpacing: '0.08em', color: 'var(--primary)' }}
                    >
                      {activeInvite.code}
                    </span>
                    <div className="row-gap-8">
                      <button
                        type="button"
                        className="btn btn-sm btn-tonal"
                        onClick={async () => {
                          try {
                            await navigator.clipboard.writeText(activeInvite.code);
                            onCopySuccess(`Copied invite code ${activeInvite.code}`);
                          } catch {
                            onCopySuccess(`Invite code: ${activeInvite.code}`);
                          }
                        }}
                      >
                        <Copy size={14} />
                        Copy
                      </button>
                      <button
                        type="button"
                        className="btn btn-sm btn-outlined"
                        disabled={busy}
                        onClick={() => handleEnable(true)}
                        title="Replace this code with a new one"
                      >
                        <RefreshCw size={14} />
                        New Code
                      </button>
                    </div>
                  </div>
                  <span className="muted-text" style={{ fontSize: 12 }}>
                    Works once · expires {formatInviteExpiry(activeInvite.expiresAtMillis)}
                  </span>
                </>
              ) : (
                <>
                  <span className="muted-text" style={{ fontSize: 14 }}>
                    No active code. Create one to invite someone: it works once and expires after 24
                    hours.
                  </span>
                  <button
                    type="button"
                    className="btn btn-primary"
                    disabled={!isGoogleSignedIn || busy}
                    onClick={() => handleEnable(true)}
                  >
                    <Share2 size={16} />
                    {busy ? 'Creating Code...' : 'Create Invite Code'}
                  </button>
                </>
              )}
            </div>

            <div className="surface-low col-gap-8" style={{ padding: 14 }}>
              <span className="field-label" style={{ marginBottom: 0 }}>
                Collaborators ({Math.max(1, membersList.length)})
              </span>
              {membersList.length === 0 ? (
                <span className="muted-text">You are the owner of this shared profile.</span>
              ) : (
                membersList.map((m) => (
                  <div key={m.uid} className="row-between" style={{ padding: '4px 0' }}>
                    <span style={{ fontWeight: 600 }}>{m.name}</span>
                    <span className="count-badge">{m.isOwner ? 'Owner' : 'Member'}</span>
                  </div>
                ))
              )}
            </div>

            {!isOwner && (
              <button
                type="button"
                className="btn btn-danger"
                onClick={async () => {
                  setBusy(true);
                  try {
                    await onLeaveSharedProfile();
                    onDismiss();
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                <LogOut size={16} />
                Leave Shared Profile
              </button>
            )}
          </div>
        )}
      </div>
    </div>
  );
};

export const ProfileManagerModal: React.FC<{
  profiles: ProfileSummaryUi[];
  activeProfileId: number | null;
  isGoogleSignedIn: boolean;
  currentUserUid: string | null;
  onDismiss: () => void;
  onSelectProfile: (id: number) => void;
  onCreateProfile: (name: string, iconKey: string, colorArgb: number, starterPack: FocusPackKey | null) => void;
  onUpdateProfile: (profile: Profile) => void;
  onDeleteProfile: (id: number) => void;
  onEnableProfileSharing: (id: number, regenerateCode: boolean) => Promise<void>;
  onJoinSharedProfile: (inviteCode: string) => Promise<void>;
  onLeaveSharedProfile: (id: number) => Promise<void>;
  onBanner: (msg: string) => void;
}> = ({
  profiles,
  activeProfileId,
  isGoogleSignedIn,
  currentUserUid,
  onDismiss,
  onSelectProfile,
  onCreateProfile,
  onUpdateProfile,
  onDeleteProfile,
  onEnableProfileSharing,
  onJoinSharedProfile,
  onLeaveSharedProfile,
  onBanner,
}) => {
  const [showJoinBox, setShowJoinBox] = useState(false);
  const [inviteCode, setInviteCode] = useState('');
  const [joining, setJoining] = useState(false);
  const [editingProfile, setEditingProfile] = useState<Profile | null>(null);
  const [creatingProfile, setCreatingProfile] = useState(false);
  const [sharingProfileId, setSharingProfileId] = useState<number | null>(null);

  const sharingProfile = profiles.find((p) => p.profile.id === sharingProfileId)?.profile ?? null;

  return (
    <>
      <div className="modal-backdrop" role="dialog" aria-modal="true" aria-label="Manage Profiles">
        <div className="modal-panel">
          <div className="row-between">
            <div>
              <h3 className="font-display" style={{ fontSize: 20 }}>
                Profiles
              </h3>
              <p className="muted-text" style={{ margin: '2px 0 0' }}>
                Switch contexts or share a profile with family
              </p>
            </div>
            <div className="row-gap-8">
              <button
                type="button"
                className="btn btn-sm btn-outlined"
                onClick={() => setShowJoinBox((v) => !v)}
              >
                <UserPlus size={15} />
                Join
              </button>
              <button type="button" className="icon-btn" onClick={onDismiss} aria-label="Close">
                <X size={20} />
              </button>
            </div>
          </div>

          {showJoinBox && (
            <div className="surface-low col-gap-8" style={{ padding: 14 }}>
              <label className="field-label" htmlFor="join-invite-code-input" style={{ marginBottom: 0 }}>
                Enter invite code (e.g., H7K9-M2PU)
              </label>
              <div className="row-gap-8">
                <input
                  id="join-invite-code-input"
                  type="text"
                  className="input-control font-mono"
                  value={inviteCode}
                  onChange={(e) => setInviteCode(e.target.value.toUpperCase())}
                  placeholder="H7K9-M2PU"
                  maxLength={12}
                />
                <button
                  type="button"
                  className="btn btn-primary"
                  disabled={!inviteCode.trim() || joining || !isGoogleSignedIn}
                  onClick={async () => {
                    setJoining(true);
                    try {
                      await onJoinSharedProfile(inviteCode);
                      setInviteCode('');
                      setShowJoinBox(false);
                    } finally {
                      setJoining(false);
                    }
                  }}
                >
                  {joining ? 'Joining...' : 'Join'}
                </button>
              </div>
              {!isGoogleSignedIn && (
                <span className="muted-text">Sign in with Google in Settings first to join a shared profile.</span>
              )}
            </div>
          )}

          <div className="col-gap-8">
            {profiles.map(({ profile, routineCount, dueCount }) => {
              const isSelected = profile.id === activeProfileId;
              const hex = argbToCssHex(profile.colorArgb);
              const isOwner = !profile.isShared || !profile.ownerUid || profile.ownerUid === currentUserUid;

              return (
                <div
                  key={profile.id}
                  className="card"
                  style={{
                    padding: 12,
                    borderColor: isSelected ? hex : 'var(--card-border)',
                    background: isSelected ? argbWithAlpha(profile.colorArgb, 0.08) : 'var(--card-surface)',
                  }}
                >
                  <div className="row-between">
                    <div
                      role="button"
                      tabIndex={0}
                      onClick={() => {
                        onSelectProfile(profile.id);
                        onDismiss();
                      }}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          onSelectProfile(profile.id);
                          onDismiss();
                        }
                      }}
                      className="row-gap-12"
                      style={{ flex: 1, cursor: 'pointer', minWidth: 0 }}
                    >
                      <span
                        style={{
                          width: 40,
                          height: 40,
                          borderRadius: 'var(--r-sm)',
                          background: argbWithAlpha(profile.colorArgb, 0.16),
                          color: hex,
                          display: 'inline-flex',
                          alignItems: 'center',
                          justifyContent: 'center',
                          flexShrink: 0,
                        }}
                      >
                        <RoutineIcon iconKey={profile.iconKey} size={20} />
                      </span>
                      <div style={{ minWidth: 0 }}>
                        <div className="row-gap-8" style={{ flexWrap: 'wrap' }}>
                          <span style={{ fontWeight: 600, fontSize: 16 }}>{profile.name}</span>
                          {isSelected && (
                            <span
                              className="count-badge"
                              style={{ background: 'var(--primary-container)', color: 'var(--on-primary-container)' }}
                            >
                              Active
                            </span>
                          )}
                          {profile.isShared && (
                            <span className="count-badge" style={{ display: 'inline-flex', gap: 3 }}>
                              <Users size={11} />
                              {Math.max(1, profile.memberUids.length)}
                            </span>
                          )}
                        </div>
                        <div className="muted-text" style={{ fontSize: 12 }}>
                          {routineCount} routines{dueCount > 0 ? ` • ${dueCount} due` : ''}
                        </div>
                      </div>
                    </div>

                    <div className="row-gap-8" style={{ flexShrink: 0 }}>
                      <button
                        type="button"
                        className="icon-btn"
                        onClick={() => setSharingProfileId(profile.id)}
                        title="Share profile"
                        aria-label={`Share ${profile.name}`}
                      >
                        <Share2 size={17} />
                      </button>
                      <button
                        type="button"
                        className="icon-btn"
                        onClick={() => setEditingProfile(profile)}
                        title="Edit profile"
                        aria-label={`Edit ${profile.name}`}
                      >
                        <Edit3 size={17} />
                      </button>
                      {profile.isShared && !isOwner ? (
                        <button
                          type="button"
                          className="icon-btn"
                          style={{ color: 'var(--error)' }}
                          onClick={() => void onLeaveSharedProfile(profile.id)}
                          title="Leave shared profile"
                          aria-label={`Leave ${profile.name}`}
                        >
                          <LogOut size={17} />
                        </button>
                      ) : (
                        profiles.length > 1 && (
                          <button
                            type="button"
                            className="icon-btn"
                            style={{ color: 'var(--error)' }}
                            onClick={() => onDeleteProfile(profile.id)}
                            title="Delete profile"
                            aria-label={`Delete ${profile.name}`}
                          >
                            <Trash2 size={17} />
                          </button>
                        )
                      )}
                    </div>
                  </div>
                </div>
              );
            })}
          </div>

          <button
            type="button"
            className="btn btn-primary"
            onClick={() => setCreatingProfile(true)}
          >
            <Plus size={18} />
            New Profile
          </button>
        </div>
      </div>

      {creatingProfile && (
        <ProfileEditorModal
          existing={null}
          onDismiss={() => setCreatingProfile(false)}
          onSave={(name, iconKey, colorArgb, pack) => {
            onCreateProfile(name, iconKey, colorArgb, pack);
            setCreatingProfile(false);
          }}
        />
      )}

      {editingProfile && (
        <ProfileEditorModal
          existing={editingProfile}
          onDismiss={() => setEditingProfile(null)}
          onSave={(name, iconKey, colorArgb) => {
            onUpdateProfile({ ...editingProfile, name, iconKey, colorArgb });
            setEditingProfile(null);
          }}
        />
      )}

      {sharingProfile && (
        <ShareProfileModal
          profile={sharingProfile}
          isGoogleSignedIn={isGoogleSignedIn}
          currentUserUid={currentUserUid}
          onDismiss={() => setSharingProfileId(null)}
          onEnableSharing={(regen) => onEnableProfileSharing(sharingProfile.id, regen)}
          onLeaveSharedProfile={() => onLeaveSharedProfile(sharingProfile.id)}
          onCopySuccess={onBanner}
        />
      )}
    </>
  );
};
