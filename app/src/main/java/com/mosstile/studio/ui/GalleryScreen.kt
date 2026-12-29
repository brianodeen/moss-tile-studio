package com.mosstile.studio.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mosstile.studio.data.SavedCreation
import com.mosstile.studio.ui.theme.MossAmber
import com.mosstile.studio.ui.theme.MossBorder
import com.mosstile.studio.ui.theme.MossError
import com.mosstile.studio.ui.theme.MossPrimary
import com.mosstile.studio.ui.theme.MossSurface
import com.mosstile.studio.ui.theme.MossTextMuted

@Composable
fun GalleryScreen(
    state: StudioUiState,
    viewModel: StudioViewModel,
    onLoadedIntoCreate: () -> Unit
) {
    var selected by remember { mutableStateOf<SavedCreation?>(null) }

    if (state.gallery.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(24.dp)
            ) {
                Icon(Icons.Default.PhotoLibrary, null, tint = MossTextMuted, modifier = Modifier.size(44.dp))
                Text("No saved creations yet", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(
                    "Generated small drafts and tiled upscaled images are automatically saved here.",
                    fontSize = 13.sp,
                    color = MossTextMuted
                )
            }
        }
        return
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        contentPadding = PaddingValues(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(state.gallery, key = { it.id }) { item ->
            val thumb = remember(item.primaryFilePath) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
                    BitmapFactory.decodeFile(item.primaryFilePath, opts)?.asImageBitmap()
                }.getOrNull()
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = MossSurface),
                border = BorderStroke(1.dp, MossBorder),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.clickable { selected = item }
            ) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .background(Color.Black)
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb,
                                contentDescription = item.prompt,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        val badgeColor = if (item.upscaledFilePath != null) MossPrimary else MossAmber
                        val badgeText = if (item.upscaledFilePath != null) {
                            "Tiled ${item.displayWidth}×${item.displayHeight}"
                        } else {
                            "Base ${item.baseWidth}×${item.baseHeight}"
                        }
                        Text(
                            text = badgeText,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.Black,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(badgeColor)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = item.prompt.ifBlank { "(Imported image)" },
                        fontSize = 11.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MossTextMuted,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }
        }
    }

    selected?.let { item ->
        val baseBmp = remember(item.baseFilePath) { BitmapFactory.decodeFile(item.baseFilePath) }
        val upBmp = remember(item.upscaledFilePath) {
            item.upscaledFilePath?.let { BitmapFactory.decodeFile(it) }
        }

        AlertDialog(
            onDismissRequest = { selected = null },
            containerColor = MossSurface,
            title = {
                Text(
                    text = "${item.displayWidth}×${item.displayHeight}" +
                        if (item.tileCount > 0) " · ${item.tileCount} tiles" else " · Draft",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (baseBmp != null && upBmp != null) {
                        BeforeAfterComparisonView(
                            baseBitmap = baseBmp,
                            upscaledBitmap = upBmp,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else if (baseBmp != null) {
                        TileGridOverlayPreview(
                            bitmap = baseBmp,
                            gridPlan = null,
                            currentTileIndex = -1,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Text(
                        text = item.prompt.ifBlank { "(No prompt)" },
                        fontSize = 12.sp,
                        color = MossTextMuted,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Seed: ${item.seed}",
                        fontSize = 11.sp,
                        color = MossTextMuted
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.loadCreationIntoWorkspace(item)
                        selected = null
                        onLoadedIntoCreate()
                    }
                ) {
                    Icon(Icons.Default.GridView, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open / Upscale")
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            viewModel.deleteCreation(item)
                            selected = null
                        }
                    ) {
                        Icon(Icons.Default.Delete, null, tint = MossError, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Delete", color = MossError)
                    }
                    TextButton(onClick = { selected = null }) {
                        Text("Close")
                    }
                }
            }
        )
    }
}
