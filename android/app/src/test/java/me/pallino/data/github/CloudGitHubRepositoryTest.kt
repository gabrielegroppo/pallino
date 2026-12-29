package me.pallino.data.github

import me.pallino.data.ProjectId
import me.pallino.data.SpaceId
import me.pallino.data.account.CloudAccount
import me.pallino.data.account.CloudError
import me.pallino.data.account.CloudProfile
import me.pallino.data.account.CloudResult
import me.pallino.data.account.remote.CloudSession
import me.pallino.data.github.remote.CloudGitHubRepository
import me.pallino.data.github.remote.HttpGitHubApi
import me.pallino.data.remote.CloudHttp
import me.pallino.data.remote.CloudJson
import me.pallino.data.remote.HttpRequest
import me.pallino.data.remote.HttpResponse
import me.pallino.data.remote.HttpTransport
import me.pallino.data.sync.CapabilitiesRepository
import me.pallino.data.sync.ServerCapabilities
import me.pallino.data.sync.remote.CapabilitiesDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.time.Instant

/** The connection to GitHub against a server that answers as pallino-cloud's /v1/github does (API.md, «Issue di GitHub»). */
class CloudGitHubRepositoryTest {
    private val casa = SpaceId("casa-here")
    private val lavoro = SpaceId("lavoro-here")
    private val app = ProjectId("app-here")

    /** Gives [answer] to whatever is asked with the session's token. */
    private class Server : HttpTransport {
        val requests = mutableListOf<HttpRequest>()
        var answer = HttpResponse(200, """{"connection":null}""")
        var isDown = false
        override fun send(request: HttpRequest): HttpResponse {
            requests += request
            if (isDown) throw IOException("no network")
            return if (request.headers["Authorization"] == "Bearer a1") answer else refusal(401, "unauthorized")
        }

        fun refuse(status: Int, code: String) { answer = refusal(status, code) }
        private fun refusal(status: Int, code: String) = HttpResponse(status, """{"error":{"code":"$code","message":"$code"}}""")
    }

    private class Session : CloudSession {
        override val account = MutableStateFlow<CloudAccount>(CloudAccount.SignedIn("https://cloud.example.org", CloudProfile("ada@example.org", "Ada", "L", "u1")))
        override suspend fun <T> authorized(call: suspend (server: String, token: String) -> CloudResult<T>): CloudResult<T> = call("https://cloud.example.org", "a1")
    }

    private class Capabilities : CapabilitiesRepository {
        val known = MutableStateFlow<ServerCapabilities?>(ServerCapabilities(protocol = 2, gitHub = true))
        override suspend fun capabilities(): CloudResult<ServerCapabilities> = CloudResult.Ok(known.value!!)
        override fun observeCapabilities(): Flow<ServerCapabilities?> = known
    }

    private class Places(here: GitHubPlaces.OnAccount) : GitHubPlaces {
        val here = MutableStateFlow(here)
        override fun observe(): StateFlow<GitHubPlaces.OnAccount> = here
    }

    private val server = Server()
    private val session = Session()
    private val capabilities = Capabilities()
    private val places = Places(GitHubPlaces.OnAccount(mapOf(casa to "r-casa", lavoro to "r-lavoro"), setOf(casa), mapOf(app to "r-app")))
    private val gitHub = CloudGitHubRepository(session, HttpGitHubApi(CloudHttp(server, Dispatchers.Unconfined)), places, capabilities)

    private fun GitHubResult<GitHubConnection?>.value() = (this as GitHubResult.Done).value

    @Test fun offeredOnlySignedInToAServerThatCan() = runBlocking {
        assertTrue(gitHub.observeOffered().first())
        assertEquals(setOf(casa), gitHub.observeSpaces().first())
        capabilities.known.value = ServerCapabilities(protocol = 2)
        assertFalse(gitHub.observeOffered().first())
        capabilities.known.value = ServerCapabilities(protocol = 2, gitHub = true)
        session.account.value = CloudAccount.SignedOut
        assertFalse(gitHub.observeOffered().first())
        assertTrue(gitHub.observeSpaces().first().isEmpty())
    }

    @Test fun theServerSaysWhetherItCan() {
        fun read(json: String) = CloudJson.decodeFromString<CapabilitiesDto>(json).toModel().gitHub
        assertTrue(read("""{"sync":{"protocol":2},"github":true}"""))
        assertFalse(read("""{"sync":{"protocol":2},"github":false}"""))
        // a server from before says nothing of it
        assertFalse(read("""{"sync":{"protocol":2}}"""))
    }

    @Test fun withoutAConnectionThereIsNone() = runBlocking {
        assertNull(gitHub.connection().value())
        assertEquals("GET" to "https://cloud.example.org/v1/github", server.requests.single().let { it.method to it.url })
    }

    @Test fun aCodeToTypeIsReadWithWhereIssuesWillGo() = runBlocking {
        server.answer = HttpResponse(201, """{"connection":{"state":"pending","problem":null,"user_code":"WDJB-MJHT",
            "verification_url":"https://github.com/login/device","code_expires_at":"2026-12-29T10:15:00Z","login":null,"space_id":"r-casa","project_id":"r-app",
            "installed":false,"install_url":"https://github.com/apps/pallino/installations/new","issues":0,"synced_at":null}}""")
        val c = gitHub.connect(GitHubPlace(casa, app)).value()!!
        val sent = server.requests.single()
        assertEquals("POST" to "https://cloud.example.org/v1/github", sent.method to sent.url)
        assertEquals(mapOf("space_id" to JsonPrimitive("r-casa"), "project_id" to JsonPrimitive("r-app")), Json.parseToJsonElement(sent.body!!).jsonObject.toMap())
        assertEquals(GitHubConnection(GitHubState.Pending, code = GitHubCode("WDJB-MJHT", "https://github.com/login/device"), place = GitHubPlace(casa, app),
            installUrl = "https://github.com/apps/pallino/installations/new"), c)
    }

    @Test fun aWorkingConnectionIsRead() = runBlocking {
        server.answer = HttpResponse(200, """{"connection":{"state":"active","problem":"unreachable","user_code":null,"verification_url":null,"login":"ada",
            "space_id":"R-CASA","project_id":null,"installed":true,"install_url":"https://x.example","issues":3,"synced_at":"2026-12-29T10:00:00.123456Z"}}""")
        assertEquals(GitHubConnection(GitHubState.Active, GitHubProblem.Unreachable, login = "ada", place = GitHubPlace(casa), installed = true,
            installUrl = "https://x.example", issues = 3, syncedAt = Instant.parse("2026-12-29T10:00:00.123456Z")), gitHub.connection().value())
    }

    @Test fun aSpaceNotOnThisPhoneIsToldFromNoneAtAll() = runBlocking {
        server.answer = HttpResponse(200, """{"connection":{"state":"active","space_id":"r-elsewhere"}}""")
        gitHub.connection().value()!!.let { assertNull(it.place); assertTrue(it.elsewhere) }
        server.answer = HttpResponse(200, """{"connection":{"state":"active","space_id":null}}""")
        gitHub.connection().value()!!.let { assertNull(it.place); assertFalse(it.elsewhere) }
    }

    @Test fun whatANewerServerSaysDoesNotLoseTheConnection() = runBlocking {
        server.answer = HttpResponse(200, """{"connection":{"state":"paused","problem":"something_new","synced_at":"yesterday","more":1}}""")
        val c = gitHub.connection().value()!!
        assertEquals(GitHubState.Ended, c.state)
        assertNull(c.problem)
        assertNull(c.syncedAt)
    }

    @Test fun movingSendsNoProjectAsNull() = runBlocking {
        server.answer = HttpResponse(200, """{"connection":{"state":"active","space_id":"r-casa"}}""")
        gitHub.move(GitHubPlace(casa))
        val sent = server.requests.single()
        assertEquals("PATCH", sent.method)
        assertEquals(JsonNull, Json.parseToJsonElement(sent.body!!).jsonObject.getValue("project_id"))
    }

    @Test fun aPlaceNotYetOnTheAccountIsRefusedBeforeAsking() = runBlocking {
        assertEquals(GitHubResult.Refused(GitHubRefusal.NotOnAccount), gitHub.connect(GitHubPlace(SpaceId("new"))))
        assertEquals(GitHubResult.Refused(GitHubRefusal.NotOnAccount), gitHub.connect(GitHubPlace(casa, ProjectId("new"))))
        assertTrue(server.requests.isEmpty())
    }

    @Test fun lookingAndDisconnectingHaveNothingToRead() = runBlocking {
        server.answer = HttpResponse(202, "")
        assertEquals(GitHubResult.Done(Unit), gitHub.look())
        server.answer = HttpResponse(204, "")
        assertEquals(GitHubResult.Done(Unit), gitHub.disconnect())
        assertEquals(listOf("POST /v1/github/sync", "DELETE /v1/github"), server.requests.map { it.method + " " + it.url.substringAfter("example.org") })
    }

    @Test fun whatTheServerRefusesIsSaidForWhatItIs() = runBlocking {
        val refusals = mapOf(
            (409 to "space_shared") to GitHubRefusal.SpaceShared, (409 to "already_connected") to GitHubRefusal.AlreadyConnected,
            (503 to "github_unavailable") to GitHubRefusal.NoAnswer, (503 to "disabled") to GitHubRefusal.NotAvailable, (404 to "not_found") to GitHubRefusal.NotFound,
        )
        for ((said, refusal) in refusals) {
            server.refuse(said.first, said.second)
            assertEquals(said.second, GitHubResult.Refused(refusal), gitHub.connect(GitHubPlace(casa)))
        }
        server.refuse(429, "too_many_requests")
        assertEquals(GitHubResult.Failed(CloudError.TooManyAttempts), gitHub.connect(GitHubPlace(casa)))
        server.isDown = true
        assertEquals(GitHubResult.Failed(CloudError.Unreachable), gitHub.connection())
    }
}
