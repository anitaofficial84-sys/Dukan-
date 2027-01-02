package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.HaryanaItemTemplate
import com.example.data.Product
import com.example.data.haryanaCategories
import com.example.data.haryanaReadyCatalog
import com.example.ui.components.CardShape28
import com.example.ui.components.CircularIconBadge
import com.example.ui.components.SoftCard
import com.example.ui.components.StatusPill

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickPackSheet(
    existingProductNames: Set<String>,
    onDismiss: () -> Unit,
    onAddItems: (List<Product>) -> Unit,
    onCustomItem: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }

    val selectedIds = remember { mutableStateMapOf<String, Boolean>() }
    val editedPrices = remember { mutableStateMapOf<String, String>() }
    val editedCosts = remember { mutableStateMapOf<String, String>() }
    val editedStocks = remember { mutableStateMapOf<String, Double>() }

    val normalizedExisting = remember(existingProductNames) {
        existingProductNames.map { it.trim().lowercase() }.toSet()
    }

    val visibleItems = remember(searchQuery, selectedCategory) {
        haryanaReadyCatalog.filter { item ->
            val matchesCategory = selectedCategory == "All" || item.categoryChip == selectedCategory
            matchesCategory && item.matches(searchQuery)
        }
    }

    val availableInView = remember(visibleItems, normalizedExisting) {
        visibleItems.filter { it.displayName.lowercase() !in normalizedExisting }
    }
    val allVisibleSelected = availableInView.isNotEmpty() && availableInView.all { selectedIds[it.id] == true }

    val totalSelected = selectedIds.count { (id, checked) ->
        checked && haryanaReadyCatalog.firstOrNull { it.id == id }?.displayName?.lowercase() !in normalizedExisting
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
        ) {
            // Header row with "+ Custom" escape hatch
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                CircularIconBadge(
                    icon = Icons.Default.FlashOn,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    iconTint = MaterialTheme.colorScheme.primary,
                    size = 42.dp,
                    iconSize = 22.dp
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Haryana Ready List",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${haryanaReadyCatalog.size} top items • Edit price & tick to add",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { onCustomItem(searchQuery.trim()) },
                    shape = RoundedCornerShape(50.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("ready_list_custom_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Custom", maxLines = 1, softWrap = false)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Search bar supporting generic Hindi/English names & brands
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search tel, doodh, Vita, Amul, MDH…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("haryana_list_search_input")
            )

            Spacer(Modifier.height(8.dp))

            // Category chips + Select All toggle
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    items(haryanaCategories) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat },
                            label = { Text(cat, maxLines = 1) }
                        )
                    }
                }
                Spacer(Modifier.width(4.dp))
                TextButton(
                    onClick = {
                        val target = !allVisibleSelected
                        availableInView.forEach { selectedIds[it.id] = target }
                    },
                    enabled = availableInView.isNotEmpty(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("quick_pack_select_all")
                ) {
                    Text(if (allVisibleSelected) "Clear" else "Select All", maxLines = 1)
                }
            }

            Spacer(Modifier.height(6.dp))

            if (visibleItems.isEmpty()) {
                Surface(
                    shape = CardShape28,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp)
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text(
                            text = "No matching item in Haryana list",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Add \"${searchQuery.trim()}\" manually with just 3 fields.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = { onCustomItem(searchQuery.trim()) },
                            shape = RoundedCornerShape(50.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Add as Custom Item")
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(min = 180.dp, max = 420.dp)
                ) {
                    items(visibleItems, key = { it.id }) { item ->
                        val alreadyAdded = item.displayName.lowercase() in normalizedExisting
                        val isChecked = !alreadyAdded && selectedIds[item.id] == true
                        val priceText = editedPrices[item.id] ?: formatDefaultPrice(item.defaultSellPrice)
                        val parsedPrice = priceText.toDoubleOrNull()
                        val isPriceEdited = editedPrices.containsKey(item.id) &&
                            parsedPrice != null &&
                            parsedPrice != item.defaultSellPrice
                        val costText = editedCosts[item.id].orEmpty()
                        val qty = editedStocks[item.id] ?: item.defaultStock

                        HaryanaItemCard(
                            item = item,
                            alreadyAdded = alreadyAdded,
                            isChecked = isChecked,
                            priceText = priceText,
                            costText = costText,
                            isPriceEdited = isPriceEdited,
                            stockQty = qty,
                            onToggle = {
                                if (!alreadyAdded) {
                                    selectedIds[item.id] = !isChecked
                                }
                            },
                            onPriceChange = { raw ->
                                if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                                    editedPrices[item.id] = raw
                                    // Auto-tick when user customizes price for convenience
                                    if (!alreadyAdded && raw.toDoubleOrNull() != null && !isChecked) {
                                        selectedIds[item.id] = true
                                    }
                                }
                            },
                            onCostChange = { raw ->
                                if (raw.isEmpty() || raw.matches(Regex("^\\d*\\.?\\d{0,2}$"))) {
                                    editedCosts[item.id] = raw
                                    if (!alreadyAdded && raw.toDoubleOrNull() != null && !isChecked) {
                                        selectedIds[item.id] = true
                                    }
                                }
                            },
                            onCycleStock = {
                                val next = when (qty.toInt()) {
                                    in 0..14 -> 20.0
                                    in 15..29 -> 50.0
                                    else -> 10.0
                                }
                                editedStocks[item.id] = next
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Sticky bottom batch-add bar
            Button(
                onClick = {
                    val toAdd = haryanaReadyCatalog
                        .filter { selectedIds[it.id] == true && it.displayName.lowercase() !in normalizedExisting }
                        .map { t ->
                            val resolvedPrice = editedPrices[t.id]?.toDoubleOrNull()?.takeIf { it >= 0.0 }
                                ?: t.defaultSellPrice
                            val resolvedCost = editedCosts[t.id]?.toDoubleOrNull()?.takeIf { it >= 0.0 } ?: 0.0
                            val resolvedStock = editedStocks[t.id] ?: t.defaultStock
                            Product(
                                name = t.displayName,
                                brand = t.brandName,
                                category = t.productCategory,
                                variant = t.packSize,
                                unit = t.unit,
                                purchasePrice = resolvedCost,
                                sellingPrice = resolvedPrice,
                                mrp = resolvedPrice,
                                gstPercent = t.gstPercent,
                                stockQty = resolvedStock,
                                minStock = 5.0
                            )
                        }
                    if (toAdd.isNotEmpty()) {
                        onAddItems(toAdd)
                    }
                },
                enabled = totalSelected > 0,
                shape = RoundedCornerShape(50.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("quick_pack_add_button")
            ) {
                Icon(
                    imageVector = if (totalSelected > 0) Icons.Default.CheckCircle else Icons.Default.AddCircleOutline,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (totalSelected > 0) "Add $totalSelected Items to Inventory" else "Tick Items to Add",
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HaryanaItemCard(
    item: HaryanaItemTemplate,
    alreadyAdded: Boolean,
    isChecked: Boolean,
    priceText: String,
    costText: String,
    isPriceEdited: Boolean,
    stockQty: Double,
    onToggle: () -> Unit,
    onPriceChange: (String) -> Unit,
    onCostChange: (String) -> Unit,
    onCycleStock: () -> Unit
) {
    SoftCard(
        shape = CardShape28,
        shadowElevation = if (isChecked) 8.dp else 4.dp,
        containerColor = if (isChecked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.surface,
        border = if (isChecked) BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
        else null,
        onClick = if (!alreadyAdded) onToggle else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Checkbox(
                    checked = isChecked,
                    onCheckedChange = if (!alreadyAdded) {
                        { onToggle() }
                    } else null,
                    enabled = !alreadyAdded,
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary
                    )
                )
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Text(
                        text = item.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = if (alreadyAdded) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${item.categoryChip} • ${item.unit}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isPriceEdited) {
                            Text(
                                text = "Edited",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                if (alreadyAdded) {
                    StatusPill(
                        text = "Added",
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (!alreadyAdded) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp)
                ) {
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = onPriceChange,
                        label = { Text("Sell ₹", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("price_input_${item.id}")
                    )
                    OutlinedTextField(
                        value = costText,
                        onValueChange = onCostChange,
                        label = { Text("Cost ₹", style = MaterialTheme.typography.labelSmall) },
                        placeholder = { Text("0") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        textStyle = MaterialTheme.typography.bodyMedium,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cost_input_${item.id}")
                    )
                    FilterChip(
                        selected = false,
                        onClick = onCycleStock,
                        label = {
                            Text(
                                "Qty ${stockQty.toInt()}",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    )
                }
            }
        }
    }
}

private fun formatDefaultPrice(value: Double): String {
    return if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
}
