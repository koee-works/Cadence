package com.example.ui.util

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.BabyChangingStation
import androidx.compose.material.icons.rounded.Bathtub
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.Crib
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Kitchen
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LocalCafe
import androidx.compose.material.icons.rounded.LocalLaundryService
import androidx.compose.material.icons.rounded.Medication
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Pool
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SelfImprovement
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stroller
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Vaccines
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material.icons.rounded.Yard
import androidx.compose.ui.graphics.vector.ImageVector

enum class IconCategory(val label: String) {
    CARE("Care"),
    HEALTH("Health"),
    FITNESS("Fitness"),
    WORK("Work"),
    HOME("Home"),
    TIME("Time"),
}

data class IconChoice(
    val key: String,
    val label: String,
    val icon: ImageVector,
    val category: IconCategory,
)

object RoutineIcons {

    val allChoices: List<IconChoice> = listOf(
        // Care & Parenting
        IconChoice("child_care", "Care", Icons.Rounded.ChildCare, IconCategory.CARE),
        IconChoice("baby_changing_station", "Diaper", Icons.Rounded.BabyChangingStation, IconCategory.CARE),
        IconChoice("crib", "Crib / Nap", Icons.Rounded.Crib, IconCategory.CARE),
        IconChoice("stroller", "Stroller", Icons.Rounded.Stroller, IconCategory.CARE),
        IconChoice("restaurant", "Feeding", Icons.Rounded.Restaurant, IconCategory.CARE),
        IconChoice("local_cafe", "Bottle / Drink", Icons.Rounded.LocalCafe, IconCategory.CARE),
        IconChoice("bathtub", "Bath", Icons.Rounded.Bathtub, IconCategory.CARE),
        IconChoice("water_drop", "Wipe / Water", Icons.Rounded.WaterDrop, IconCategory.CARE),

        // Health & Wellness
        IconChoice("medication", "Meds", Icons.Rounded.Medication, IconCategory.HEALTH),
        IconChoice("vaccines", "Drops / Dose", Icons.Rounded.Vaccines, IconCategory.HEALTH),
        IconChoice("thermostat", "Temperature", Icons.Rounded.Thermostat, IconCategory.HEALTH),
        IconChoice("monitor_heart", "Vitals", Icons.Rounded.MonitorHeart, IconCategory.HEALTH),
        IconChoice("favorite", "Health", Icons.Rounded.Favorite, IconCategory.HEALTH),
        IconChoice("bedtime", "Sleep", Icons.Rounded.Bedtime, IconCategory.HEALTH),
        IconChoice("spa", "Calm", Icons.Rounded.Spa, IconCategory.HEALTH),
        IconChoice("mood", "Mood", Icons.Rounded.Mood, IconCategory.HEALTH),

        // Fitness & Outdoors
        IconChoice("directions_walk", "Walk", Icons.AutoMirrored.Rounded.DirectionsWalk, IconCategory.FITNESS),
        IconChoice("directions_run", "Run", Icons.AutoMirrored.Rounded.DirectionsRun, IconCategory.FITNESS),
        IconChoice("fitness_center", "Workout", Icons.Rounded.FitnessCenter, IconCategory.FITNESS),
        IconChoice("directions_bike", "Cycling", Icons.AutoMirrored.Rounded.DirectionsBike, IconCategory.FITNESS),
        IconChoice("pool", "Swim", Icons.Rounded.Pool, IconCategory.FITNESS),
        IconChoice("self_improvement", "Stretch / Focus", Icons.Rounded.SelfImprovement, IconCategory.FITNESS),
        IconChoice("park", "Outdoors", Icons.Rounded.Park, IconCategory.FITNESS),
        IconChoice("wb_sunny", "Daytime", Icons.Rounded.WbSunny, IconCategory.FITNESS),

        // Work & Study
        IconChoice("laptop_mac", "Work", Icons.Rounded.LaptopMac, IconCategory.WORK),
        IconChoice("menu_book", "Read / Study", Icons.AutoMirrored.Rounded.MenuBook, IconCategory.WORK),
        IconChoice("edit_note", "Journal", Icons.Rounded.EditNote, IconCategory.WORK),
        IconChoice("lightbulb", "Idea", Icons.Rounded.Lightbulb, IconCategory.WORK),
        IconChoice("headphones", "Audio", Icons.Rounded.Headphones, IconCategory.WORK),
        IconChoice("coffee", "Coffee Break", Icons.Rounded.Coffee, IconCategory.WORK),
        IconChoice("email", "Inbox", Icons.Rounded.Email, IconCategory.WORK),
        IconChoice("checklist", "Checklist", Icons.Rounded.Checklist, IconCategory.WORK),

        // Home & Pets
        IconChoice("home", "Home", Icons.Rounded.Home, IconCategory.HOME),
        IconChoice("cleaning_services", "Tidy", Icons.Rounded.CleaningServices, IconCategory.HOME),
        IconChoice("local_laundry_service", "Laundry", Icons.Rounded.LocalLaundryService, IconCategory.HOME),
        IconChoice("kitchen", "Kitchen", Icons.Rounded.Kitchen, IconCategory.HOME),
        IconChoice("pets", "Pets", Icons.Rounded.Pets, IconCategory.HOME),
        IconChoice("yard", "Plants", Icons.Rounded.Yard, IconCategory.HOME),
        IconChoice("shopping_cart", "Errands", Icons.Rounded.ShoppingCart, IconCategory.HOME),
        IconChoice("music_note", "Music", Icons.Rounded.MusicNote, IconCategory.HOME),

        // Time & Badges
        IconChoice("schedule", "Routine", Icons.Rounded.Schedule, IconCategory.TIME),
        IconChoice("timer", "Timer", Icons.Rounded.Timer, IconCategory.TIME),
        IconChoice("alarm", "Alarm", Icons.Rounded.Alarm, IconCategory.TIME),
        IconChoice("notifications_active", "Alert", Icons.Rounded.NotificationsActive, IconCategory.TIME),
        IconChoice("star", "Milestone", Icons.Rounded.Star, IconCategory.TIME),
        IconChoice("bolt", "Energy", Icons.Rounded.Bolt, IconCategory.TIME),
        IconChoice("eco", "Nature", Icons.Rounded.Eco, IconCategory.TIME),
        IconChoice("label", "Tag", Icons.AutoMirrored.Rounded.Label, IconCategory.TIME),
    )

    private val choicesByKey = allChoices.associateBy { it.key }

    fun resolve(key: String): ImageVector =
        choicesByKey[key]?.icon ?: Icons.Rounded.Schedule

    fun labelFor(key: String): String =
        choicesByKey[key]?.label ?: "Routine"
}
