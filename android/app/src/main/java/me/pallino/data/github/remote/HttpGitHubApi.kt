package me.pallino.data.github.remote

import me.pallino.data.account.CloudError
import me.pallino.data.account.CloudResult
import me.pallino.data.github.GitHubRefusal
import me.pallino.data.github.GitHubResult
import me.pallino.data.remote.CloudHttp
import me.pallino.data.remote.CloudJson

/** [GitHubApi] over HTTP, as JSON. */
internal class HttpGitHubApi(private val http: CloudHttp) : GitHubApi {
    override suspend fun connection(server: String, token: String) = answer { http.call(server, "GET", PATH, token, errorFor = it, read = ::read) }

    override suspend fun connect(server: String, token: String, place: GitHubPlaceDto) =
        answer { http.call(server, "POST", PATH, token, CloudJson.encodeToString(place), it, ::read) }

    override suspend fun move(server: String, token: String, place: GitHubPlaceDto) =
        answer { http.call(server, "PATCH", PATH, token, CloudJson.encodeToString(place), it, ::read) }

    override suspend fun look(server: String, token: String) = answer { http.call(server, "POST", "$PATH/sync", token, errorFor = it) { } }

    override suspend fun disconnect(server: String, token: String) = answer { http.call(server, "DELETE", PATH, token, errorFor = it) { } }

    private fun read(body: String): GitHubConnectionDto? = CloudJson.decodeFromString<GitHubDto>(body).connection

    /** [call], with what the account refused (API.md, «Issue di GitHub») read as an answer of its own. */
    private suspend fun <T> answer(call: suspend (errorFor: (Int, String?) -> CloudError?) -> CloudResult<T>): CloudResult<GitHubResult<T>> {
        var refused: GitHubRefusal? = null
        val result = call { status, code -> refusalOf(status, code)?.let { refused = it; CloudError.Rejected(it.name) } }
        return when (result) {
            is CloudResult.Ok -> CloudResult.Ok(GitHubResult.Done(result.value))
            is CloudResult.Failed -> refused?.let { CloudResult.Ok(GitHubResult.Refused(it)) } ?: result
        }
    }

    private companion object {
        const val PATH = "/v1/github"

        fun refusalOf(status: Int, code: String?): GitHubRefusal? = when {
            status == 404 -> GitHubRefusal.NotFound
            status == 409 && code == "space_shared" -> GitHubRefusal.SpaceShared
            status == 409 && code == "already_connected" -> GitHubRefusal.AlreadyConnected
            status == 503 && code == "github_unavailable" -> GitHubRefusal.NoAnswer
            status == 503 && code == "disabled" -> GitHubRefusal.NotAvailable
            else -> null
        }
    }
}
