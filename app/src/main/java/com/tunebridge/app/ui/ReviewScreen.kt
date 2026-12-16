package com.tunebridge.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunebridge.app.data.local.MigrationTrackEntity
import com.tunebridge.app.domain.model.CatalogTrack
import com.tunebridge.app.domain.model.MigrationStatus
import com.tunebridge.app.ui.theme.AmbientGlassBackground
import com.tunebridge.app.ui.theme.IosDivider
import com.tunebridge.app.ui.theme.IosGlassCard
import com.tunebridge.app.ui.theme.IosSegmentedControl
import com.tunebridge.app.ui.theme.LocalIosColors

@Composable
fun ReviewScreen(
    tracks: List<MigrationTrackEntity>,
    onBack: () -> Unit,
    onConfirmCandidate: (MigrationTrackEntity, CatalogTrack) -> Unit,
    onExportReport: () -> Unit
) {
    val colors = LocalIosColors.current
    var selectedSegment by remember { mutableIntStateOf(0) }

    val allPending = remember(tracks) {
        tracks.filter {
            val st = it.migrationStatus()
            st == MigrationStatus.NEEDS_REVIEW || st == MigrationStatus.NO_MATCH || st == MigrationStatus.FAILED
        }
    }

    val filtered = remember(allPending, selectedSegment) {
        when (selectedSegment) {
            1 -> allPending.filter { it.migrationStatus() == MigrationStatus.NEEDS_REVIEW }
            2 -> allPending.filter {
                val st = it.migrationStatus()
                st == MigrationStatus.NO_MATCH || st == MigrationStatus.FAILED
            }
            else -> allPending
        }
    }

    AmbientGlassBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 圆润磨砂导航栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.glassSurface)
                        .clickable(onClick = onBack)
                        .padding(start = 8.dp, end = 14.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = "返回",
                        tint = colors.systemBlue
                    )
                    Text(
                        text = "返回",
                        color = colors.systemBlue,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Text(
                    text = "待处理 (${allPending.size})",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary
                )

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.glassSurface)
                        .clickable(onClick = onExportReport)
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        text = "导出",
                        color = colors.systemBlue,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // iOS 胶囊分段控制器
            IosSegmentedControl(
                options = listOf("全部", "待确认", "未匹配"),
                selectedIndex = selectedSegment,
                onSelect = { selectedSegment = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
            )

            Spacer(Modifier.height(6.dp))

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "当前分类下没有需要处理的曲目",
                        color = colors.labelSecondary,
                        fontSize = 15.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "top_spacer", contentType = "spacer") { Spacer(Modifier.height(4.dp)) }
                    items(
                        items = filtered,
                        key = { it.sourceId },
                        contentType = { "review_track" }
                    ) { item ->
                        IosReviewTrackCard(
                            entity = item,
                            onConfirmCandidate = { candidate -> onConfirmCandidate(item, candidate) }
                        )
                    }
                    item(key = "bottom_spacer", contentType = "spacer") { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@Composable
private fun IosReviewTrackCard(
    entity: MigrationTrackEntity,
    onConfirmCandidate: (CatalogTrack) -> Unit
) {
    val colors = LocalIosColors.current
    val source = remember(entity.sourceId, entity.title, entity.artistsJson) { entity.toSourceTrack() }
    val candidates = remember(entity.candidatesJson) { entity.decodeCandidates() }

    IosGlassCard(cornerRadius = 22.dp) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = source.title,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = buildString {
                    append(source.displayArtist)
                    if (source.album.isNotBlank()) append(" · ${source.album}")
                },
                fontSize = 13.sp,
                color = colors.labelSecondary
            )

            if (!entity.errorMessage.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = entity.errorMessage,
                    fontSize = 12.sp,
                    color = colors.accentRed
                )
            }

            if (candidates.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                IosDivider(startIndent = 0.dp)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "候选匹配版本",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.labelSecondary
                )
                Spacer(Modifier.height(6.dp))

                candidates.take(3).forEachIndexed { idx, cand ->
                    if (idx > 0) {
                        IosDivider(startIndent = 0.dp)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${cand.track.title} - ${cand.track.artistName}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.labelPrimary
                            )
                            Text(
                                text = "置信度 ${(cand.score * 100).toInt()}% · ${cand.reason}",
                                fontSize = 12.sp,
                                color = colors.labelSecondary
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Button(
                            onClick = { onConfirmCandidate(cand.track) },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.accentRed,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.height(34.dp)
                        ) {
                            Text("导入", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
