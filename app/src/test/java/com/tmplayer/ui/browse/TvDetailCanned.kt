package com.tmplayer.ui.browse

import com.tmplayer.data.DetailAction
import com.tmplayer.i18n.Messages
import com.tmplayer.online.HttpResponse
import com.tmplayer.online.HttpTransport
import com.tmplayer.ui.icons.TmIcons
import java.net.URLDecoder

/** The download button in each state the page can find it in; downloading is at 45 percent. */
internal fun tvDownloadRow(action: DetailAction, s: Messages) = when (action) {
    DetailAction.CancelDownload -> DetailRow(action, s.commonCancel, TmIcons.Close, onSelect = {}, progress = 0.45f, status = s.gridStageDownloading)
    DetailAction.InDownloads -> DetailRow(action, s.detailRoundDownloaded, TmIcons.Check, onSelect = {}, enabled = false)
    else -> DetailRow(action, s.gridDownload, TmIcons.Download, onSelect = {})
}

/** A TMDB that knows one film and one show, and serves no picture. */
internal fun tvDetailTmdb(trailerKnown: Boolean) = HttpTransport { request ->
    val url = URLDecoder.decode(request.url, "UTF-8")
    val videos = if (trailerKnown) {
        """[{"site":"YouTube","key":"YE7VzlLtp-4","type":"Trailer","official":true,"iso_639_1":"en","published_at":"2008-05-20"}]"""
    } else {
        "[]"
    }
    val story = "A rabbit's quiet morning is broken by three rodents, and the meadow is not the same after he answers them."
    val rest = """"genres":[{"name":"Animation"},{"name":"Comedy"}],"vote_average":6.5,"vote_count":200,"credits":{"cast":[],"crew":[]},"videos":{"results":$videos},"recommendations":{"results":[]},"similar":{"results":[]}"""
    val body = when {
        "search/movie" in url && "Meadow" in url ->
            """{"results":[{"id":1,"title":"Meadow Morning","original_title":"Meadow Morning","release_date":"2008-04-10","overview":"$story","poster_path":null,"backdrop_path":null}]}"""
        "/movie/1?" in url -> """{"id":1,"overview":"$story","runtime":90,$rest,"release_dates":{"results":[]}}"""
        "search/tv" in url && "Harbour" in url ->
            """{"results":[{"id":2,"name":"Harbour Notes","original_name":"Harbour Notes","first_air_date":"2020-01-01","overview":"$story","poster_path":null,"backdrop_path":null}]}"""
        "/tv/2?" in url -> """{"id":2,"overview":"$story","number_of_seasons":1,"created_by":[{"name":"Ada Field"}],$rest,"content_ratings":{"results":[]},"seasons":[]}"""
        else -> return@HttpTransport HttpResponse(404, body = "{}".toByteArray())
    }
    HttpResponse(200, body = body.toByteArray())
}
