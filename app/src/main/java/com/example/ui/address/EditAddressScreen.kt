package com.example.ui.address

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.maps.StaticMapSnapshotProvider
import com.example.ui.icons.AppIcons
import com.example.ui.theme.TelemetryMonoStyle
import com.example.viewmodel.AddressEditorViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditAddressScreen(
    viewModel: AddressEditorViewModel,
    mapSnapshotProvider: StaticMapSnapshotProvider,
    isOnline: Boolean,
    onSaved: () -> Unit,
    onDeleted: () -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.editorState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val coordsText = remember(state.latitude, state.longitude) {
        String.format(Locale.US, "%.6f, %.6f", state.latitude, state.longitude)
    }

    val currentRadiusIndex = remember(state.radiusMeters) {
        AddressEditorViewModel.RADIUS_STEPS.indexOfFirst { it >= state.radiusMeters }
            .takeIf { it >= 0 } ?: 0
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(
                            if (state.editingId != null) R.string.edit_address_title else R.string.add_address_title
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("edit_address_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                actions = {
                    if (state.editingId != null) {
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.testTag("edit_address_delete_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.action_delete),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top Interactive Map Picker (strictly clipped to its container)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(248.dp)
            ) {
                InteractiveTilePickerMap(
                    latitude = state.latitude,
                    longitude = state.longitude,
                    zoom = state.zoom,
                    radiusMeters = state.radiusMeters,
                    mapStyle = state.mapStyle,
                    isOnline = isOnline,
                    searchQuery = state.searchQuery,
                    searchResults = state.searchResults,
                    isSearching = state.isSearching,
                    mapSnapshotProvider = mapSnapshotProvider,
                    onMapCenterMoved = viewModel::onMapCenterMoved,
                    onCycleMapStyle = viewModel::cycleMapStyle,
                    onRecenterMyLocation = {
                        val recentered = viewModel.onRecenterMyLocation()
                        if (!recentered) {
                            scope.launch {
                                snackbarHostState.showSnackbar("Waiting for live GPS signal…")
                            }
                        }
                    },
                    onSearchQueryChanged = viewModel::onSearchQueryChanged,
                    onSearchSubmitted = viewModel::submitSearchNow,
                    onSelectSearchResult = viewModel::selectSearchResult,
                    modifier = Modifier.fillMaxSize()
                )

                if (state.isReverseGeocoding) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(2.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Scrollable Address Form on solid opaque surface
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.background)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Private Reference Name
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.address_name_label),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    CleanAddressTextField(
                        value = state.addressName,
                        onValueChange = viewModel::updateAddressName,
                        placeholder = stringResource(R.string.address_name_hint),
                        testTag = "edit_address_name_input"
                    )
                    Text(
                        text = stringResource(R.string.address_name_helper),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 2. Address Shown on Photos
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.address_shown_header),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    CleanAddressTextField(
                        value = state.streetAddress,
                        onValueChange = viewModel::updateStreetAddress,
                        label = stringResource(R.string.address_field_label),
                        placeholder = "Street, landmark or sector",
                        maxLines = 2,
                        testTag = "edit_address_street_input"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CleanAddressTextField(
                            value = state.city,
                            onValueChange = viewModel::updateCity,
                            label = stringResource(R.string.city_field_label),
                            placeholder = "City",
                            modifier = Modifier.weight(1f),
                            testTag = "edit_address_city_input"
                        )
                        CleanAddressTextField(
                            value = state.state,
                            onValueChange = viewModel::updateState,
                            label = stringResource(R.string.state_field_label),
                            placeholder = "State",
                            modifier = Modifier.weight(1f),
                            testTag = "edit_address_state_input"
                        )
                    }

                    CleanAddressTextField(
                        value = state.country,
                        onValueChange = viewModel::updateCountry,
                        label = stringResource(R.string.country_field_label),
                        placeholder = "Country",
                        testTag = "edit_address_country_input"
                    )
                }

                // 3. Map Coordinates + Copy
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.map_coordinates_header),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = coordsText,
                            style = TelemetryMonoStyle.copy(fontSize = 14.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("edit_address_coords_text")
                        )
                        IconButton(
                            onClick = {
                                clipboardManager.setText(AnnotatedString(coordsText))
                                scope.launch {
                                    snackbarHostState.showSnackbar("Coordinates copied")
                                }
                            },
                            modifier = Modifier.testTag("edit_address_copy_coords_button")
                        ) {
                            Icon(
                                imageVector = AppIcons.ContentCopy,
                                contentDescription = stringResource(R.string.cd_copy_coordinates),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                // 4. Address Radius (25 m .. 1000 m)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.address_radius_header),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "${state.radiusMeters} m",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("edit_address_radius_value")
                        )
                    }
                    Slider(
                        value = currentRadiusIndex.toFloat(),
                        onValueChange = { viewModel.updateRadiusStep(it.roundToInt()) },
                        valueRange = 0f..(AddressEditorViewModel.RADIUS_STEPS.lastIndex.toFloat()),
                        steps = AddressEditorViewModel.RADIUS_STEPS.size - 2,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("edit_address_radius_slider")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "25 m",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "1000 m",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // 5. Save Address Action
                Button(
                    onClick = {
                        viewModel.saveAddress(activateImmediately = true, onSaved = onSaved)
                    },
                    enabled = !state.isSaving,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("edit_address_save_button")
                ) {
                    Text(
                        text = stringResource(R.string.save_address_button),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    if (showDeleteConfirm && state.editingId != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Saved Address?") },
            text = { Text("This custom address will be removed from your saved list.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val idToDelete = state.editingId ?: return@TextButton
                        showDeleteConfirm = false
                        viewModel.deleteAddress(idToDelete, onDeleted = onDeleted)
                    }
                ) {
                    Text(
                        text = stringResource(R.string.action_delete),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun CleanAddressTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    maxLines: Int = 1,
    testTag: String? = null
) {
    val fieldModifier = if (testTag != null) {
        modifier
            .fillMaxWidth()
            .testTag(testTag)
    } else {
        modifier.fillMaxWidth()
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = label?.let { { Text(it) } },
        placeholder = {
            Text(
                text = placeholder,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
            )
        },
        singleLine = maxLines == 1,
        maxLines = maxLines,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface
        ),
        modifier = fieldModifier
    )
}
