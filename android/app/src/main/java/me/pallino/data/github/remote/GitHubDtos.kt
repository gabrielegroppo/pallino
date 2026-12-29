package me.pallino.data.github.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * The GitHub routes of Pallino Cloud's API v1 (/v1/github, API.md «Issue di GitHub») as they travel. Spaces and projects are
 * their ids on the account; times are ISO-8601 text. Only GitHubApi and the repository use them.
 */

/** The answer of every route that has one: [connection] is null without one. */
@Serializable
internal data class GitHubDto(val connection: GitHubConnectionDto? = null)

@Serializable
internal data class GitHubConnectionDto(
    val state: String,
    val problem: String? = null,
    @SerialName("user_code") val userCode: String? = null,
    @SerialName("verification_url") val verificationUrl: String? = null,
    val login: String? = null,
    @SerialName("space_id") val spaceId: String? = null,
    @SerialName("project_id") val projectId: String? = null,
    val installed: Boolean = false,
    @SerialName("install_url") val installUrl: String = "",
    val issues: Int = 0,
    @SerialName("synced_at") val syncedAt: String? = null,
)

/** POST and PATCH /v1/github: where new issues go. */
@Serializable
internal data class GitHubPlaceDto(@SerialName("space_id") val spaceId: String, @SerialName("project_id") val projectId: String?)
