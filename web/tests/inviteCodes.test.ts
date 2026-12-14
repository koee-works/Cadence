import assert from 'node:assert/strict';
import test from 'node:test';
import {
  INVITE_ALPHABET,
  generateInviteCode,
  inviteCheckCharacter,
  parseInviteCode,
} from '../src/sync/inviteCodes';

// Shared test vectors: InviteCodesTest.kt checks the same values.
export const VECTORS: Array<[string, string]> = [
  ['H7K9M2P', 'U'],
  ['AAAAAAA', 'A'],
  ['9999999', 'D'],
];

test('the alphabet has no look-alike characters', () => {
  for (const ch of '01ILO') assert.ok(!INVITE_ALPHABET.includes(ch), ch);
  assert.equal(INVITE_ALPHABET.length, 31);
});

test('generated codes are well-formed and pass their own check', () => {
  for (let i = 0; i < 500; i++) {
    const code = generateInviteCode();
    assert.match(code, /^[A-HJKMNP-Z2-9]{4}-[A-HJKMNP-Z2-9]{4}$/);
    assert.deepEqual(parseInviteCode(code), { ok: true, code });
  }
});

test('accepts spacing, lower case, and missing hyphens', () => {
  const code = generateInviteCode();
  const raw = code.replace('-', '').toLowerCase();
  assert.deepEqual(parseInviteCode(` ${raw.slice(0, 4)} ${raw.slice(4)} `), { ok: true, code });
});

test('catches every mistyped character and every swap of neighbours', () => {
  for (let n = 0; n < 200; n++) {
    const code = generateInviteCode().replace('-', '');
    for (let i = 0; i < 8; i++) {
      for (const ch of INVITE_ALPHABET) {
        if (ch === code[i]) continue;
        const typo = code.slice(0, i) + ch + code.slice(i + 1);
        assert.deepEqual(parseInviteCode(typo), { ok: false, reason: 'typo' }, typo);
      }
      if (i < 7 && code[i] !== code[i + 1]) {
        const swapped = code.slice(0, i) + code[i + 1] + code[i] + code.slice(i + 2);
        assert.deepEqual(parseInviteCode(swapped), { ok: false, reason: 'typo' }, swapped);
      }
    }
  }
});

test('reports the wrong length separately from typos', () => {
  assert.deepEqual(parseInviteCode('H7K9-M2P'), { ok: false, reason: 'length' });
  assert.deepEqual(parseInviteCode('H7K9-M2PU'), { ok: true, code: 'H7K9-M2PU' });
  assert.deepEqual(parseInviteCode('H7K9-M2PQ-X'), { ok: false, reason: 'length' });
  assert.deepEqual(parseInviteCode('O1IL-ABCD'), { ok: false, reason: 'typo' });
});

test('check characters match the shared vectors', () => {
  for (const [body, expected] of VECTORS) {
    assert.equal(inviteCheckCharacter(body), expected, body);
  }
});
