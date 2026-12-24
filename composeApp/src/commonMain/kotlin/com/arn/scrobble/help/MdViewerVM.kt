package com.arn.scrobble.help

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arn.scrobble.utils.PlatformStuff
import com.arn.scrobble.utils.VariantStuff
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import pano_scrobbler.composeapp.generated.resources.Res

class MdViewerVM(
    embeddedPath: String
) : ViewModel() {
    private val _searchTerm = MutableStateFlow("")
    private var inited = false

    private enum class MdTag {
        android, desktop, tv, nonplay
    }

    private val currentPlatform = when {
        PlatformStuff.isDesktop -> MdTag.desktop
        PlatformStuff.isTv -> MdTag.tv
        else -> MdTag.android
    }

    private val nonPlayTag = if (VariantStuff.isNonPlay)
        MdTag.nonplay
    else
        null

    // solo testi inclusi nell'app: nessuna richiesta in rete
    val mdBlocks = flow { emit(Res.readBytes(embeddedPath).decodeToString()) }
        .mapLatest {
            MdParser.parseMarkdown(it)
        }
        .combine(_searchTerm) { items, term ->
            val filtered = mutableListOf<MdNode.Block>()

            var keeping = true
            items.forEachIndexed { index, block ->
                if (block is MdNode.Block.Heading) {
                    keeping = if (index == 0 && block.level == 1) {
                        false
                    } else {
                        block.children.firstOrNull()
                            .let {
                                if (it is MdNode.InlineNode.TextSpan) {
                                    val tagStartIdx = it.text.indexOf("[")
                                    val tagEndIdx = it.text.indexOf("]")

                                    val tags =
                                        if (tagStartIdx == 0 && tagEndIdx > 0)
                                            it.text.substring(1, tagEndIdx).split(",")
                                                .mapNotNull { tag ->
                                                    val tag = tag.trim()
                                                    MdTag.entries.firstOrNull { mdTag ->
                                                        mdTag.name == tag
                                                    }
                                                }
                                        else
                                            emptyList()

                                    val platformFilter = tags.isEmpty() ||
                                            tags.contains(currentPlatform) ||
                                            tags.contains(nonPlayTag)

                                    val searchFilter =
                                        term.isBlank() || it.text.indexOf(
                                            term,
                                            if (tags.isNotEmpty()) tagEndIdx + 1 else 0,
                                            ignoreCase = true
                                        ) >= 0

                                    platformFilter && searchFilter
                                } else
                                    true
                            }
                    }
                }

                if (keeping) filtered.add(block)
            }

            filtered.toList()
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, null)

    fun setFilter(searchTerm: String) {
        _searchTerm.value = searchTerm.trim()
    }
}