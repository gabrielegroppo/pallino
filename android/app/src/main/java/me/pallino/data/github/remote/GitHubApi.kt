package me.pallino.data.github.remote

import me.pallino.data.account.CloudResult
import me.pallino.data.github.GitHubResult

/**
 * The GitHub routes of Pallino Cloud's API v1, with the session. What the account refuses is an answer like any other
 * ([GitHubResult.Refused]); [CloudResult.Failed] is for what keeps the question from being answered (no network, an ended
 * session), so that the session renews itself as for every call. [HttpGitHubApi] is the one that travels.
 */
internal interface GitHubApi {
    suspend fun connection(server: String, token: String): CloudResult<GitHubResult<GitHubConnectionDto?>>
    suspend fun connect(server: String, token: String, place: GitHubPlaceDto): CloudResult<GitHubResult<GitHubConnectionDto?>>
    suspend fun move(server: String, token: String, place: GitHubPlaceDto): CloudResult<GitHubResult<GitHubConnectionDto?>>
    suspend fun look(server: String, token: String): CloudResult<GitHubResult<Unit>>
    suspend fun disconnect(server: String, token: String): CloudResult<GitHubResult<Unit>>
}
