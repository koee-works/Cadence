"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
exports.VECTORS = void 0;
const strict_1 = __importDefault(require("node:assert/strict"));
const node_test_1 = __importDefault(require("node:test"));
const inviteCodes_1 = require("../src/sync/inviteCodes");
// Shared test vectors: InviteCodesTest.kt checks the same values.
exports.VECTORS = [
    ['H7K9M2P', 'U'],
    ['AAAAAAA', 'A'],
    ['9999999', 'D'],
];
(0, node_test_1.default)('the alphabet has no look-alike characters', () => {
    for (const ch of '01ILO')
        strict_1.default.ok(!inviteCodes_1.INVITE_ALPHABET.includes(ch), ch);
    strict_1.default.equal(inviteCodes_1.INVITE_ALPHABET.length, 31);
});
(0, node_test_1.default)('generated codes are well-formed and pass their own check', () => {
    for (let i = 0; i < 500; i++) {
        const code = (0, inviteCodes_1.generateInviteCode)();
        strict_1.default.match(code, /^[A-HJKMNP-Z2-9]{4}-[A-HJKMNP-Z2-9]{4}$/);
        strict_1.default.deepEqual((0, inviteCodes_1.parseInviteCode)(code), { ok: true, code });
    }
});
(0, node_test_1.default)('accepts spacing, lower case, and missing hyphens', () => {
    const code = (0, inviteCodes_1.generateInviteCode)();
    const raw = code.replace('-', '').toLowerCase();
    strict_1.default.deepEqual((0, inviteCodes_1.parseInviteCode)(` ${raw.slice(0, 4)} ${raw.slice(4)} `), { ok: true, code });
});
(0, node_test_1.default)('catches every mistyped character and every swap of neighbours', () => {
    for (let n = 0; n < 200; n++) {
        const code = (0, inviteCodes_1.generateInviteCode)().replace('-', '');
        for (let i = 0; i < 8; i++) {
            for (const ch of inviteCodes_1.INVITE_ALPHABET) {
                if (ch === code[i])
                    continue;
                const typo = code.slice(0, i) + ch + code.slice(i + 1);
                strict_1.default.deepEqual((0, inviteCodes_1.parseInviteCode)(typo), { ok: false, reason: 'typo' }, typo);
            }
            if (i < 7 && code[i] !== code[i + 1]) {
                const swapped = code.slice(0, i) + code[i + 1] + code[i] + code.slice(i + 2);
                strict_1.default.deepEqual((0, inviteCodes_1.parseInviteCode)(swapped), { ok: false, reason: 'typo' }, swapped);
            }
        }
    }
});
(0, node_test_1.default)('reports the wrong length separately from typos', () => {
    strict_1.default.deepEqual((0, inviteCodes_1.parseInviteCode)('H7K9-M2P'), { ok: false, reason: 'length' });
    strict_1.default.deepEqual((0, inviteCodes_1.parseInviteCode)('H7K9-M2PU'), { ok: true, code: 'H7K9-M2PU' });
    strict_1.default.deepEqual((0, inviteCodes_1.parseInviteCode)('H7K9-M2PQ-X'), { ok: false, reason: 'length' });
    strict_1.default.deepEqual((0, inviteCodes_1.parseInviteCode)('O1IL-ABCD'), { ok: false, reason: 'typo' });
});
(0, node_test_1.default)('check characters match the shared vectors', () => {
    for (const [body, expected] of exports.VECTORS) {
        strict_1.default.equal((0, inviteCodes_1.inviteCheckCharacter)(body), expected, body);
    }
});
