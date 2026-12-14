/**
 * Invite codes for shared profiles: "keycards" like H7K9-M2PU.
 *
 * - 8 characters from an alphabet without look-alikes (no 0/O, 1/I/L), shown as XXXX-XXXX.
 * - The last character is a check character: the sum of each character's value times its
 *   position (1 to 7), mod 31. Because 31 is prime, this catches every single mistyped
 *   character and every swap of two neighbours before anything is sent.
 *
 * Keep in step with InviteCodes.kt (Android) and InviteCodes.swift (iOS); the shared test
 * vectors are in tests/inviteCodes.test.ts and InviteCodesTest.kt.
 */
export const INVITE_ALPHABET = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
const N = INVITE_ALPHABET.length; // 31

/** Check character for the first 7 characters: sum of value × position (1-based), mod 31. */
export function inviteCheckCharacter(body: string): string {
  let sum = 0;
  for (let i = 0; i < body.length; i++) {
    const value = INVITE_ALPHABET.indexOf(body[i]);
    if (value < 0) throw new Error(`Invalid invite character: ${body[i]}`);
    sum += (i + 1) * value;
  }
  return INVITE_ALPHABET[sum % N];
}

function hasValidCheckCharacter(code8: string): boolean {
  return inviteCheckCharacter(code8.slice(0, 7)) === code8[7];
}

export type InviteCodeParse =
  | { ok: true; code: string }
  | { ok: false; reason: 'length' | 'typo' };

/** Cleans up what someone typed or pasted and checks it before any lookup. */
export function parseInviteCode(raw: string): InviteCodeParse {
  const cleaned = raw.toUpperCase().replace(/[^A-Z0-9]/g, '');
  if (cleaned.length !== 8) return { ok: false, reason: 'length' };
  if ([...cleaned].some((ch) => !INVITE_ALPHABET.includes(ch)) || !hasValidCheckCharacter(cleaned)) {
    return { ok: false, reason: 'typo' };
  }
  return { ok: true, code: `${cleaned.slice(0, 4)}-${cleaned.slice(4)}` };
}

export const INVITE_CODE_LENGTH_MESSAGE = 'Enter the 8-character code, like H7K9-M2PU.';
export const INVITE_CODE_TYPO_MESSAGE =
  'That code doesn’t look right. Check it for typos, or ask for a new code.';

/** A new random code with its check character. */
export function generateInviteCode(random: () => number = Math.random): string {
  let body = '';
  for (let i = 0; i < 7; i++) body += INVITE_ALPHABET[Math.floor(random() * N)];
  const code = body + inviteCheckCharacter(body);
  return `${code.slice(0, 4)}-${code.slice(4)}`;
}

/** How long a new invite code stays valid. */
export const INVITE_LIFETIME_MILLIS = 24 * 60 * 60 * 1000;
