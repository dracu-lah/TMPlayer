package com.tmplayer.data

import com.tmplayer.i18n.L
import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.dto.MessageAnimation
import dev.g000sha256.tdl.dto.MessagePhoto
import dev.g000sha256.tdl.dto.MessageSourceChatHistory
import dev.g000sha256.tdl.dto.MessageText
import dev.g000sha256.tdl.dto.MessageVideo
import dev.g000sha256.tdl.dto.ReportSponsoredResult
import dev.g000sha256.tdl.dto.ReportSponsoredResultAdsHidden
import dev.g000sha256.tdl.dto.ReportSponsoredResultFailed
import dev.g000sha256.tdl.dto.ReportSponsoredResultOk
import dev.g000sha256.tdl.dto.ReportSponsoredResultOptionRequired
import dev.g000sha256.tdl.dto.ReportSponsoredResultPremiumRequired
import dev.g000sha256.tdl.dto.SponsoredMessage

/**
 * The only app boundary allowed to perform Telegram sponsored-message operations.
 *
 * Keeping the protocol DTOs here makes it impossible for a sponsored card to become a playable
 * [MediaItem] by accident.
 */
class SponsoredMessageRepository(private val td: TdlClient) {

    suspend fun load(chatId: Long): SponsoredBatch {
        val response = td.getChatSponsoredMessages(chatId).value()
        return SponsoredBatch(
            messages = response.messages.map(::mapSponsoredMessage),
            messagesBetween = response.messagesBetween.coerceAtLeast(0),
        )
    }

    suspend fun markViewed(chatId: Long, messageId: Long) {
        td.viewMessages(
            chatId = chatId,
            messageIds = longArrayOf(messageId),
            source = MessageSourceChatHistory(),
            forceRead = false,
        ).value()
    }

    suspend fun click(chatId: Long, messageId: Long, media: Boolean) {
        td.clickChatSponsoredMessage(
            chatId = chatId,
            messageId = messageId,
            isMediaClick = media,
            fromFullscreen = false,
        ).value()
    }

    suspend fun report(
        chatId: Long,
        messageId: Long,
        optionId: ByteArray = byteArrayOf(),
    ): SponsoredReportOutcome = mapReportResult(
        td.reportChatSponsoredMessage(chatId, messageId, optionId).value(),
    )
}

internal fun mapSponsoredMessage(message: SponsoredMessage): SponsoredItem {
    val content = message.content
    val text = when (content) {
        is MessageText -> content.text.text
        is MessageAnimation -> content.caption.text
        is MessagePhoto -> content.caption.text
        is MessageVideo -> content.caption.text
        else -> ""
    }
    val mini = when (content) {
        is MessageAnimation -> content.animation.minithumbnail?.data
        is MessagePhoto -> content.photo.minithumbnail?.data
        is MessageVideo -> content.video.minithumbnail?.data
        else -> null
    }
    val thumbnailId = when (content) {
        is MessageAnimation -> content.animation.thumbnail?.file?.id ?: 0
        is MessagePhoto -> content.photo.sizes.maxByOrNull { it.width * it.height }?.photo?.id ?: 0
        is MessageVideo -> content.video.thumbnail?.file?.id ?: 0
        else -> 0
    }
    return SponsoredItem(
        messageId = message.messageId,
        label = if (message.isRecommended) L.sponsoredRecommended else L.sponsoredLabel,
        title = message.title,
        text = text,
        buttonText = message.buttonText,
        sponsorInfo = message.sponsor.info,
        additionalInfo = message.additionalInfo,
        sponsorUrl = message.sponsor.url,
        canBeReported = message.canBeReported,
        miniThumbnail = mini,
        thumbnailFileId = thumbnailId,
    )
}

private fun mapReportResult(result: ReportSponsoredResult): SponsoredReportOutcome = when (result) {
    is ReportSponsoredResultOptionRequired -> SponsoredReportOutcome.Options(
        title = result.title,
        options = result.options.map { SponsoredReportOption(it.id.copyOf(), it.text) },
    )
    is ReportSponsoredResultOk -> SponsoredReportOutcome.Reported
    is ReportSponsoredResultAdsHidden -> SponsoredReportOutcome.AdsHidden
    is ReportSponsoredResultPremiumRequired -> SponsoredReportOutcome.PremiumRequired
    is ReportSponsoredResultFailed -> SponsoredReportOutcome.Unavailable
}

/**
 * Inserts sponsored cards without changing the media list or its count.
 *
 * A spacing of zero means Telegram wants one card after all ordinary items. Positive spacing is
 * the minimum number of ordinary items between cards; unused sponsor messages are not repeated.
 *
 * A card takes a grid's whole row, so in a grid of [columns], each item taking [span] of them, a
 * card that falls inside a row is held back to the row's end. The default is a list.
 */
fun <T> placeSponsored(
    media: List<T>,
    sponsored: SponsoredBatch?,
    columns: Int = 1,
    span: (T) -> Int = { 1 },
): List<MediaFeedEntry<T>> {
    val ads = sponsored?.messages.orEmpty()
    if (ads.isEmpty()) return media.map { MediaFeedEntry.Media(it) }
    val spacing = sponsored?.messagesBetween ?: 0
    if (spacing == 0) {
        return media.map { MediaFeedEntry.Media(it) } + MediaFeedEntry.Sponsored(ads.first())
    }

    val row = columns.coerceAtLeast(1)
    val output = ArrayList<MediaFeedEntry<T>>(media.size + ads.size)
    var adIndex = 0
    var since = 0
    var used = 0
    media.forEachIndexed { index, item ->
        val width = span(item).coerceIn(1, row)
        // An item with no room left starts the next row, as the grid lays it.
        used = if (used + width > row) width else used + width
        output += MediaFeedEntry.Media(item)
        since++
        val next = media.getOrNull(index + 1)
        val rowEnds = next == null || used + span(next).coerceIn(1, row) > row
        if (since >= spacing && rowEnds && adIndex < ads.size) {
            output += MediaFeedEntry.Sponsored(ads[adIndex++])
            since = 0
            used = 0
        }
    }
    return output
}

sealed interface MediaFeedEntry<out T> {
    data class Media<T>(val item: T) : MediaFeedEntry<T>
    data class Sponsored(val item: SponsoredItem) : MediaFeedEntry<Nothing>
}

fun isSponsoredTextFullyVisible(top: Float, bottom: Float, viewportHeight: Float): Boolean =
    viewportHeight > 0f && top >= 0f && bottom <= viewportHeight && bottom >= top

/**
 * [isSponsoredTextFullyVisible] for a block as Compose measures it. [top] and [bottom] are where the
 * whole block is in the window (its position plus its size, not clipped); [shownTop] and [shownBottom]
 * are what is left of it after the window and any scrolling parent clip it (`boundsInWindow`, which is
 * an EMPTY rect for a block scrolled out, so it alone would read as "inside"). Shown only when the block
 * is inside the viewport and none of it is clipped away: Telegram's terms allow the viewed signal for a
 * shown message only.
 */
fun isSponsoredBlockShown(top: Float, bottom: Float, shownTop: Float, shownBottom: Float, viewportHeight: Float): Boolean =
    bottom > top && isSponsoredTextFullyVisible(top, bottom, viewportHeight) && shownBottom - shownTop >= bottom - top - 1f
