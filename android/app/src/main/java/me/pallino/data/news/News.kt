package me.pallino.data.news

/** What is new in a [part] of the app ("Timeline"), a thing a line. */
data class News(val part: String, val lines: List<String>)
