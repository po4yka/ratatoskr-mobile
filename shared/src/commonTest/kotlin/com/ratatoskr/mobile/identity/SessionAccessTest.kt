package com.ratatoskr.mobile.identity

import com.ratatoskr.mobile.api.generated.model.ServiceCapabilities
import com.ratatoskr.mobile.archive.ArchiveProvider
import com.ratatoskr.mobile.github.GithubAccess
import com.ratatoskr.mobile.github.GithubActionMode
import com.ratatoskr.mobile.library.LibraryAccess
import com.ratatoskr.mobile.source.SourceAccess
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SessionAccessTest {
    private val offered =
        IdentityResult.Success(
            capabilityDocument(names = arrayOf("library.search"), freshServices = listOf(githubSection())),
        )
    private val github =
        GithubAccess.Available(GithubServiceCapability(true, setOf(GithubActionMode.Metadata, GithubActionMode.Star)))
    private val library = LibraryAccess.Available(canReplaceReadState = false)

    @Test
    fun a_renewed_session_changes_no_access() =
        runTest(UnconfinedTestDispatcher()) {
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults += offered
                    refreshResults += IdentityResult.Success(sessionCredentials())
                }
            val sessions = DeviceSessionManager(api, MemoryCredentialStorage(deviceCredentials())).apply { restore() }
            val seen = observe(sessions)

            sessions.refreshSession()

            assertEquals(listOf(github, library), seen)
        }

    @Test
    fun capabilities_that_are_read_again_change_no_access() =
        runTest(UnconfinedTestDispatcher()) {
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults += offered
                    capabilityResults += offered
                }
            val sessions = DeviceSessionManager(api, MemoryCredentialStorage(deviceCredentials())).apply { restore() }
            val seen = observe(sessions)

            sessions.refreshCapabilities()

            assertEquals(listOf(github, library), seen)
        }

    @Test
    fun a_sign_out_ends_every_access() =
        runTest(UnconfinedTestDispatcher()) {
            val api = FakePlatformIdentityApi().apply { capabilityResults += offered }
            val sessions = DeviceSessionManager(api, MemoryCredentialStorage(deviceCredentials())).apply { restore() }
            val seen = observe(sessions)

            sessions.signOut()

            assertEquals(setOf(GithubAccess.PairingRequired, LibraryAccess.PairingRequired), seen.takeLast(2).toSet())
        }

    @Test
    fun a_section_of_the_document_offers_the_service() =
        runTest(UnconfinedTestDispatcher()) {
            val failed = IdentityResult.Failure(IdentityFailure.Unavailable(retryable = true))
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults += failed
                    capabilityResults += IdentityResult.Success(capabilityDocument(staleServices = setOf("github")))
                    capabilityResults += failed
                    capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("library.search")))
                }
            val sessions = DeviceSessionManager(api, MemoryCredentialStorage(deviceCredentials()))
            val github = sessions.serviceAccess(backgroundScope, "github")
            val claude = sessions.serviceAccess(backgroundScope, "claude")
            assertEquals(SourceAccess.PairingRequired, github.value)

            sessions.restore()
            assertEquals(SourceAccess.CapabilitiesUnknown, github.value)
            sessions.refreshCapabilities()
            assertEquals(SourceAccess.Available to SourceAccess.NotOffered, github.value to claude.value)
            sessions.refreshCapabilities()
            assertEquals(SourceAccess.Available, github.value)
            sessions.refreshCapabilities()
            assertEquals(SourceAccess.NotOffered, github.value)
        }

    @Test
    fun an_archive_is_there_without_the_capability_to_upload() =
        runTest(UnconfinedTestDispatcher()) {
            val document = capabilityDocument(names = arrayOf("library.search"), staleServices = setOf("chatgpt", "claude"))
            val api = FakePlatformIdentityApi().apply { capabilityResults += IdentityResult.Success(document) }
            val sessions = DeviceSessionManager(api, MemoryCredentialStorage(deviceCredentials())).apply { restore() }

            ArchiveProvider.entries.forEach {
                assertEquals(SourceAccess.Available, sessions.serviceAccess(backgroundScope, it.service).value)
            }
        }

    private fun TestScope.observe(sessions: DeviceSessionManager): List<Any> {
        val seen = mutableListOf<Any>()
        val github = sessions.githubAccess(backgroundScope)
        val library = sessions.libraryAccess(backgroundScope)
        backgroundScope.launch { github.collect { seen += it } }
        backgroundScope.launch { library.collect { seen += it } }
        return seen
    }

    private fun githubSection() =
        ServiceCapabilities(
            document = Json.parseToJsonElement("""{"repository_preview":true,"repository_actions":["metadata","star"]}"""),
            observedAt = "2026-08-29T00:00:00Z",
            service = "github",
            stale = false,
        )
}
