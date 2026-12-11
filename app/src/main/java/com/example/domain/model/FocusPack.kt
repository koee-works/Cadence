package com.example.domain.model

enum class FocusPack(
    val title: String,
    val subtitle: String,
    val iconKey: String,
    val paletteIndex: Int,
    val previewItems: List<String>,
) {
    BABY_PARENTING(
        title = "Baby & Parenting",
        subtitle = "Care loops, 3h feeding timers, and diaper-to-wipe chains",
        iconKey = "child_care",
        paletteIndex = 0,
        previewItems = listOf("Diaper Change (2.5h)", "Gentle Wipe (after Diaper)", "Feeding (3h)", "Tummy Time"),
    ),
    WORK_FOCUS(
        title = "Work & Deep Focus",
        subtitle = "Flexible sprint intervals, eye-rest loops, and break chains",
        iconKey = "self_improvement",
        paletteIndex = 4,
        previewItems = listOf("Deep Work Sprint (90m)", "Stretch & Walk (after Sprint)", "Hydration & Eyes (60m)"),
    ),
    FITNESS_HEALTH(
        title = "Fitness & Recovery",
        subtitle = "Training logs with post-workout refuel & mobility chains",
        iconKey = "directions_walk",
        paletteIndex = 1,
        previewItems = listOf("Workout Session", "Protein Refuel (+15m after)", "Mobility Stretch (+30m after)"),
    ),
    HOME_PETS(
        title = "Home & Pet Care",
        subtitle = "Potty break timers, pet meal triggers, and daily tidy loops",
        iconKey = "favorite",
        paletteIndex = 6,
        previewItems = listOf("Pet Walk (4h)", "Fresh Water & Meal (after Walk)", "Kitchen Reset (Daily)"),
    ),
    MEDS_WELLNESS(
        title = "Meds & Wellness",
        subtitle = "Morning/evening dose loops with follow-up check-in timers",
        iconKey = "medication",
        paletteIndex = 2,
        previewItems = listOf("Morning Dose (Daily)", "Check-in (+60m after Dose)", "Mindful Pause (3h)"),
    ),
}
