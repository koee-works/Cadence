"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.FOCUS_PACK_BY_KEY = exports.FOCUS_PACKS = void 0;
exports.createSeedForFocusPack = createSeedForFocusPack;
exports.makeDefaultPersonalProfile = makeDefaultPersonalProfile;
const types_1 = require("./types");
const colorCodec_1 = require("../utils/colorCodec");
exports.FOCUS_PACKS = [
    {
        key: 'BABY_PARENTING',
        title: 'Baby & Parenting',
        subtitle: 'Care loops, 3h feeding timers, and diaper-to-wipe chains',
        iconKey: 'child_care',
        paletteIndex: 0,
        previewItems: [
            'Diaper Change (2.5h)',
            'Gentle Wipe (after Diaper)',
            'Feeding (3h)',
            'Tummy Time',
        ],
    },
    {
        key: 'WORK_FOCUS',
        title: 'Work & Deep Focus',
        subtitle: 'Flexible sprint intervals, eye-rest loops, and break chains',
        iconKey: 'self_improvement',
        paletteIndex: 4,
        previewItems: [
            'Deep Work Sprint (90m)',
            'Stretch & Walk (after Sprint)',
            'Hydration & Eyes (60m)',
        ],
    },
    {
        key: 'FITNESS_HEALTH',
        title: 'Fitness & Recovery',
        subtitle: 'Training logs with post-workout refuel & mobility chains',
        iconKey: 'directions_walk',
        paletteIndex: 1,
        previewItems: [
            'Workout Session',
            'Protein Refuel (+15m after)',
            'Mobility Stretch (+30m after)',
        ],
    },
    {
        key: 'HOME_PETS',
        title: 'Home & Pet Care',
        subtitle: 'Potty break timers, pet meal triggers, and daily tidy loops',
        iconKey: 'favorite',
        paletteIndex: 6,
        previewItems: [
            'Pet Walk (4h)',
            'Fresh Water & Meal (after Walk)',
            'Kitchen Reset (Daily)',
        ],
    },
    {
        key: 'MEDS_WELLNESS',
        title: 'Meds & Wellness',
        subtitle: 'Morning/evening dose loops with follow-up check-in timers',
        iconKey: 'medication',
        paletteIndex: 2,
        previewItems: [
            'Morning Dose (Daily)',
            'Check-in (+60m after Dose)',
            'Mindful Pause (3h)',
        ],
    },
];
exports.FOCUS_PACK_BY_KEY = exports.FOCUS_PACKS.reduce((acc, item) => {
    acc[item.key] = item;
    return acc;
}, {});
function createSeedForFocusPack(profileId, packKey, startId, nowMillis, existingProfileTags = []) {
    let cursor = startId;
    const nextNumericId = () => cursor++;
    const tags = [];
    const tagsByLowerName = new Map();
    existingProfileTags.forEach((t) => tagsByLowerName.set(t.name.trim().toLowerCase(), t));
    const ensureTag = (name, paletteIdx, iconKey) => {
        const key = name.trim().toLowerCase();
        const existing = tagsByLowerName.get(key);
        if (existing)
            return existing.id;
        const tag = {
            id: nextNumericId(),
            profileId,
            name,
            colorArgb: colorCodec_1.TAG_PALETTE[paletteIdx % colorCodec_1.TAG_PALETTE.length].colorArgb,
            iconKey,
            syncUuid: (0, types_1.generateUuid)(),
            updatedAtMillis: nowMillis,
        };
        tags.push(tag);
        tagsByLowerName.set(key, tag);
        return tag.id;
    };
    const routines = [];
    const crossRefs = [];
    const addRoutine = (partial, tagIds) => {
        const id = nextNumericId();
        routines.push({
            ...partial,
            id,
            syncUuid: (0, types_1.generateUuid)(),
            updatedAtMillis: nowMillis,
        });
        tagIds.forEach((tagId) => crossRefs.push({ routineId: id, tagId }));
        return id;
    };
    if (packKey === 'BABY_PARENTING') {
        const babyCareTagId = ensureTag('Baby Care', 0, 'child_care');
        const feedingTagId = ensureTag('Feeding', 1, 'restaurant');
        const hygieneTagId = ensureTag('Hygiene', 4, 'water_drop');
        const nightTagId = ensureTag('Night Shift', 2, 'bedtime');
        const diaperId = addRoutine({
            profileId,
            name: 'Diaper Change',
            notes: 'Check wetness & skin comfort; start next timer from actual change.',
            iconKey: 'child_care',
            colorArgb: colorCodec_1.TAG_PALETTE[0].colorArgb,
            ruleType: 'AFTER_COMPLETION',
            intervalMinutes: 150,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: 'Time for a quick diaper check and change.',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [babyCareTagId, hygieneTagId, nightTagId]);
        addRoutine({
            profileId,
            name: 'Gentle Wipe & Rash Check',
            notes: 'Follows each diaper change for clean skin & barrier cream.',
            iconKey: 'water_drop',
            colorArgb: colorCodec_1.TAG_PALETTE[4].colorArgb,
            ruleType: 'AFTER_DEPENDENCY',
            intervalMinutes: 30,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: diaperId,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: 'Diaper change logged — finish gentle wipe & rash check.',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [babyCareTagId, hygieneTagId]);
        addRoutine({
            profileId,
            name: 'Feeding',
            notes: '3-hour timer starts when this feeding finishes.',
            iconKey: 'restaurant',
            colorArgb: colorCodec_1.TAG_PALETTE[1].colorArgb,
            ruleType: 'AFTER_COMPLETION',
            intervalMinutes: 180,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 10,
            customReminderText: 'Feeding window approaching (3h since last feed).',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [babyCareTagId, feedingTagId, nightTagId]);
        addRoutine({
            profileId,
            name: 'Tummy Time & Burp',
            notes: 'Short daily loop session during awake windows.',
            iconKey: 'wb_sunny',
            colorArgb: colorCodec_1.TAG_PALETTE[3].colorArgb,
            ruleType: 'DAILY_LOOP',
            intervalMinutes: 240,
            loopWindowStartMinutes: 8 * 60,
            loopWindowEndMinutes: 20 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: 'Scheduled awake-window tummy time loop.',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [babyCareTagId]);
    }
    else if (packKey === 'WORK_FOCUS') {
        const focusTagId = ensureTag('Deep Work', 4, 'self_improvement');
        const breakTagId = ensureTag('Breaks', 6, 'spa');
        const sprintId = addRoutine({
            profileId,
            name: 'Deep Focus Sprint',
            notes: '90-minute focus timer starts once the previous sprint is logged.',
            iconKey: 'self_improvement',
            colorArgb: colorCodec_1.TAG_PALETTE[4].colorArgb,
            ruleType: 'AFTER_COMPLETION',
            intervalMinutes: 90,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: 'Ready for your next deep work block.',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [focusTagId]);
        addRoutine({
            profileId,
            name: 'Stretch & Eye Rest',
            notes: 'Look 20 ft away and stand up for 5 minutes after each sprint.',
            iconKey: 'spa',
            colorArgb: colorCodec_1.TAG_PALETTE[6].colorArgb,
            ruleType: 'AFTER_DEPENDENCY',
            intervalMinutes: 15,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: sprintId,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: 'Focus sprint logged — take a quick stretch & eye break.',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [breakTagId, focusTagId]);
        addRoutine({
            profileId,
            name: 'Hydration Check',
            notes: 'Hourly water refill loop during work hours.',
            iconKey: 'water_drop',
            colorArgb: colorCodec_1.TAG_PALETTE[0].colorArgb,
            ruleType: 'DAILY_LOOP',
            intervalMinutes: 60,
            loopWindowStartMinutes: 9 * 60,
            loopWindowEndMinutes: 18 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: '',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [breakTagId]);
    }
    else if (packKey === 'FITNESS_HEALTH') {
        const trainingTagId = ensureTag('Training', 1, 'directions_walk');
        const recoveryTagId = ensureTag('Recovery', 5, 'favorite');
        const workoutId = addRoutine({
            profileId,
            name: 'Workout Session',
            notes: 'Log strength, cardio, or run to trigger recovery chain.',
            iconKey: 'directions_walk',
            colorArgb: colorCodec_1.TAG_PALETTE[1].colorArgb,
            ruleType: 'MANUAL_ONLY',
            intervalMinutes: 60,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: false,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: '',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [trainingTagId]);
        addRoutine({
            profileId,
            name: 'Protein & Electrolyte Refuel',
            notes: 'Starts 15m after logging a workout.',
            iconKey: 'restaurant',
            colorArgb: colorCodec_1.TAG_PALETTE[3].colorArgb,
            ruleType: 'AFTER_DEPENDENCY',
            intervalMinutes: 30,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: workoutId,
            dependencyDelayMinutes: 15,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: 'Post-workout refuel window is open.',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [recoveryTagId]);
        addRoutine({
            profileId,
            name: 'Mobility & Foam Roll',
            notes: 'Evening cooldown or 12h recovery timer.',
            iconKey: 'favorite',
            colorArgb: colorCodec_1.TAG_PALETTE[5].colorArgb,
            ruleType: 'AFTER_COMPLETION',
            intervalMinutes: 12 * 60,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: '',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [recoveryTagId, trainingTagId]);
    }
    else if (packKey === 'HOME_PETS') {
        const petsTagId = ensureTag('Pets', 6, 'favorite');
        const homeTagId = ensureTag('Home', 7, 'cleaning_services');
        const walkId = addRoutine({
            profileId,
            name: 'Pet Walk & Potty Break',
            notes: '4-hour timer starts from last walk.',
            iconKey: 'directions_walk',
            colorArgb: colorCodec_1.TAG_PALETTE[6].colorArgb,
            ruleType: 'AFTER_COMPLETION',
            intervalMinutes: 240,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: '',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [petsTagId]);
        addRoutine({
            profileId,
            name: 'Fresh Water & Paw Wipe',
            notes: 'Follows every pet walk.',
            iconKey: 'water_drop',
            colorArgb: colorCodec_1.TAG_PALETTE[4].colorArgb,
            ruleType: 'AFTER_DEPENDENCY',
            intervalMinutes: 30,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: walkId,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: '',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [petsTagId]);
        addRoutine({
            profileId,
            name: '10-Min Kitchen Reset',
            notes: 'Daily loop tidy check.',
            iconKey: 'cleaning_services',
            colorArgb: colorCodec_1.TAG_PALETTE[7].colorArgb,
            ruleType: 'DAILY_LOOP',
            intervalMinutes: 360,
            loopWindowStartMinutes: 9 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: '',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [homeTagId]);
    }
    else if (packKey === 'MEDS_WELLNESS') {
        const medsTagId = ensureTag('Meds', 2, 'medication');
        const wellnessTagId = ensureTag('Wellness', 0, 'spa');
        const doseId = addRoutine({
            profileId,
            name: 'Daily Medication',
            notes: 'Repeats on a 12-hour daily loop.',
            iconKey: 'medication',
            colorArgb: colorCodec_1.TAG_PALETTE[2].colorArgb,
            ruleType: 'DAILY_LOOP',
            intervalMinutes: 12 * 60,
            loopWindowStartMinutes: 8 * 60,
            loopWindowEndMinutes: 20 * 60,
            dependsOnRoutineId: null,
            dependencyDelayMinutes: 0,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: '',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [medsTagId]);
        addRoutine({
            profileId,
            name: 'Symptom & Energy Check-in',
            notes: 'Triggers 60m after logging medication.',
            iconKey: 'favorite',
            colorArgb: colorCodec_1.TAG_PALETTE[0].colorArgb,
            ruleType: 'AFTER_DEPENDENCY',
            intervalMinutes: 30,
            loopWindowStartMinutes: 7 * 60,
            loopWindowEndMinutes: 21 * 60,
            dependsOnRoutineId: doseId,
            dependencyDelayMinutes: 60,
            reminderEnabled: true,
            alertQuality: 'STANDARD_NOTIFICATION',
            reminderOffsetMinutes: 0,
            customReminderText: '',
            isActive: true,
            nextDueAtMillis: null,
            lastLoggedAtMillis: null,
            snoozedUntilMillis: null,
            createdAtMillis: nowMillis,
        }, [medsTagId, wellnessTagId]);
    }
    return { tags, routines, crossRefs, nextId: cursor };
}
function makeDefaultPersonalProfile(id, nowMillis) {
    return {
        id,
        name: 'Personal',
        iconKey: 'schedule',
        colorArgb: colorCodec_1.TAG_PALETTE[0].colorArgb,
        packKey: null,
        createdAtMillis: nowMillis,
        syncUuid: (0, types_1.generateUuid)(),
        updatedAtMillis: nowMillis,
        isShared: false,
        ownerUid: null,
        inviteCode: null,
        memberUids: [],
        memberNames: {},
    };
}
