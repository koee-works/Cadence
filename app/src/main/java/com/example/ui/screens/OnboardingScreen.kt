package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.FocusPack
import com.example.ui.theme.LocalCadenceMotion
import com.example.ui.theme.LocalCadenceColors
import com.example.ui.theme.TagPalette
import com.example.ui.util.RoutineIcons

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    initialSelection: Set<FocusPack> = setOf(FocusPack.BABY_PARENTING),
    onComplete: (Set<FocusPack>) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedPacks by remember { mutableStateOf(initialSelection) }
    var expandedPack by remember { mutableStateOf<FocusPack?>(FocusPack.BABY_PARENTING) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            Surface(
                tonalElevation = 3.dp,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { onComplete(emptySet()) },
                        modifier = Modifier.testTag("onboarding_skip_blank"),
                    ) {
                        Text("Start Empty")
                    }

                    Button(
                        onClick = { onComplete(selectedPacks) },
                        enabled = selectedPacks.isNotEmpty(),
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 12.dp),
                        modifier = Modifier.testTag("onboarding_continue_button"),
                    ) {
                        Text(
                            text = if (selectedPacks.size == 1) {
                                "Create 1 Profile"
                            } else {
                                "Create ${selectedPacks.size} Profiles"
                            },
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    val extended = LocalCadenceColors.current
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = extended.cardSurface,
                        border = BorderStroke(1.dp, extended.cardBorder),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.img_calm_routine_art_1796783993347),
                                contentDescription = "Cadence calm daily routine art",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(144.dp)
                                    .clip(MaterialTheme.shapes.large),
                            )
                            Text(
                                text = "Welcome to Cadence",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "What are you tracking?",
                                style = MaterialTheme.typography.headlineLarge,
                            )
                            Text(
                                text = "Select one or more areas—Cadence creates a dedicated profile for each so your routines, timers, and daily logs stay neatly organized.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                items(FocusPack.entries, key = { it.name }) { pack ->
                    val isSelected = pack in selectedPacks
                    val isExpanded = expandedPack == pack
                    val accent = TagPalette[pack.paletteIndex % TagPalette.size]
                    val extended = LocalCadenceColors.current
                    val containerColor by animateColorAsState(
                        targetValue = if (isSelected) {
                            accent.copy(alpha = 0.14f)
                        } else {
                            extended.cardSurface
                        },
                        animationSpec = LocalCadenceMotion.current.short(),
                        label = "pack_bg",
                    )

                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = containerColor,
                        border = if (isSelected) {
                            BorderStroke(2.dp, accent)
                        } else {
                            BorderStroke(1.dp, extended.cardBorder)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize(animationSpec = LocalCadenceMotion.current.medium())
                            .clip(MaterialTheme.shapes.large)
                            .clickable {
                                selectedPacks = if (isSelected) selectedPacks - pack else selectedPacks + pack
                            }
                            .testTag("onboarding_pack_${pack.name}"),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(46.dp),
                                    shape = CircleShape,
                                    color = if (isSelected) accent else accent.copy(alpha = 0.16f),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isSelected) {
                                                Icons.Rounded.Check
                                            } else {
                                                RoutineIcons.resolve(pack.iconKey)
                                            },
                                            contentDescription = pack.title,
                                            tint = if (isSelected) LocalCadenceColors.current.heroContent else accent,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = pack.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = pack.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        expandedPack = if (isExpanded) null else pack
                                    },
                                    modifier = Modifier.testTag("onboarding_expand_${pack.name}"),
                                ) {
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                        contentDescription = if (isExpanded) "Hide included routines" else "Preview included routines",
                                    )
                                }
                            }

                            AnimatedVisibility(
                visible = isExpanded,
                enter = LocalCadenceMotion.current.expandIn(),
                exit = LocalCadenceMotion.current.collapseOut(),
            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    pack.previewItems.forEach { label ->
                                        Surface(
                                            shape = CircleShape,
                                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        ) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
