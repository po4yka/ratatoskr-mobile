package com.ratatoskr.mobile.identity

import com.ratatoskr.mobile.api.generated.model.ServiceCapabilities
import com.ratatoskr.mobile.github.GithubActionMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeviceSessionManagerTest {
    @Test
    fun current_valid_github_service_projects_preview_and_closed_actions() =
        runTest {
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults +=
                        IdentityResult.Success(
                            capabilityDocument(
                                freshServices = listOf(githubService("metadata", "track", "star")),
                            ),
                        )
                }
            val manager = DeviceSessionManager(api, MemoryCredentialStorage(deviceCredentials()))

            manager.restore()

            val github = assertIs<CapabilityState.Ready>(manager.capabilities.value).snapshot.github
            assertEquals(true, github?.repositoryPreview)
            assertEquals(
                setOf(GithubActionMode.Metadata, GithubActionMode.Track, GithubActionMode.Star),
                github?.actions,
            )
        }

    @Test
    fun missing_stale_or_malformed_github_service_is_unavailable() =
        runTest {
            val documents =
                listOf(
                    capabilityDocument(),
                    capabilityDocument(staleServices = setOf("github")),
                    capabilityDocument(
                        freshServices =
                            listOf(
                                githubService("metadata").copy(
                                    document = buildJsonObject { put("repository_preview", true) },
                                ),
                            ),
                    ),
                )

            documents.forEach { document ->
                val api = FakePlatformIdentityApi().apply { capabilityResults += IdentityResult.Success(document) }
                val manager = DeviceSessionManager(api, MemoryCredentialStorage(deviceCredentials()))
                manager.restore()
                assertNull(assertIs<CapabilityState.Ready>(manager.capabilities.value).snapshot.github)
            }
        }

    @Test
    fun capability_refresh_replaces_previous_github_actions() =
        runTest {
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults +=
                        IdentityResult.Success(capabilityDocument(freshServices = listOf(githubService("track"))))
                    capabilityResults +=
                        IdentityResult.Success(capabilityDocument(freshServices = listOf(githubService("metadata"))))
                }
            val manager = DeviceSessionManager(api, MemoryCredentialStorage(deviceCredentials()))
            manager.restore()
            assertEquals(
                setOf(GithubActionMode.Track),
                assertIs<CapabilityState.Ready>(manager.capabilities.value).snapshot.github?.actions,
            )

            manager.refreshCapabilities()

            assertEquals(
                setOf(GithubActionMode.Metadata),
                assertIs<CapabilityState.Ready>(manager.capabilities.value).snapshot.github?.actions,
            )
        }

    @Test
    fun refresh_replaces_access_and_refresh_credentials_atomically() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    refreshResults += IdentityResult.Success(sessionCredentials())
                }
            val manager = DeviceSessionManager(api, storage)

            manager.restore()
            val authorization = assertIs<IdentityResult.Success<Authorization>>(manager.refreshSession()).value

            assertEquals("access-next", authorization.accessToken)
            assertEquals("access-next", storage.credentials?.accessToken)
            assertEquals("refresh-next", storage.credentials?.refreshToken)
            assertEquals(1, api.refreshCount)
            assertEquals(2, storage.saveCount)
            assertEquals(listOf(false, true), storage.saveHistory.map { it.refreshTokenUsable })
            assertEquals(
                DeviceIdentityState.Paired(
                    origin = "https://platform.example",
                    userId = "user-1",
                    deviceId = "device-1",
                ),
                manager.state.value,
            )
        }

    @Test
    fun concurrent_refresh_callers_share_one_rotation() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val entered = CompletableDeferred<Unit>()
            val gate = CompletableDeferred<Unit>()
            val api =
                FakePlatformIdentityApi().apply {
                    refreshEntered = entered
                    refreshGate = gate
                    refreshResults += IdentityResult.Success(sessionCredentials())
                    refreshResults +=
                        IdentityResult.Success(
                            sessionCredentials(accessToken = "access-raced", refreshToken = "refresh-raced"),
                        )
                }
            val manager = DeviceSessionManager(api, storage)
            manager.restore()

            val first = async { manager.refreshSession() }
            entered.await()
            val second = async { manager.refreshSession() }
            gate.complete(Unit)
            val results = awaitAll(first, second)

            assertEquals(1, api.refreshCount)
            assertEquals(listOf("refresh-old"), api.presentedRefreshTokens)
            assertEquals(2, storage.saveCount)
            assertEquals(
                listOf("access-next", "access-next"),
                results.map { assertIs<IdentityResult.Success<Authorization>>(it).value.accessToken },
            )
        }

    @Test
    fun uncertain_refresh_recovers_without_replaying_the_link() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    refreshResults += IdentityResult.Failure(IdentityFailure.Uncertain)
                    recoveryResults +=
                        IdentityResult.Success(
                            RecoveredSession(
                                userId = "user-1",
                                deviceId = "device-1",
                                session =
                                    sessionCredentials(
                                        accessToken = "access-recovered",
                                        refreshToken = "refresh-recovered",
                                    ),
                            ),
                        )
                }
            val manager = DeviceSessionManager(api, storage)
            manager.restore()

            val authorization = assertIs<IdentityResult.Success<Authorization>>(manager.refreshSession()).value

            assertEquals("access-recovered", authorization.accessToken)
            assertEquals(listOf("refresh-old"), api.presentedRefreshTokens)
            assertEquals(1, api.refreshCount)
            assertEquals(1, api.recoveryCount)
            assertEquals("refresh-recovered", storage.credentials?.refreshToken)
            assertEquals(2, storage.saveCount)
        }

    @Test
    fun paired_elsewhere_revocation_clears_session_gracefully() =
        runTest {
            var erasureCompleted = false
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    refreshResults += IdentityResult.Failure(IdentityFailure.Unauthorized)
                    recoveryResults += IdentityResult.Failure(IdentityFailure.Unauthorized)
                }
            lateinit var manager: DeviceSessionManager
            manager =
                DeviceSessionManager(api, storage) {
                    assertFalse(manager.state.value is DeviceIdentityState.RePairingRequired)
                    erasureCompleted = true
                    true
                }
            manager.restore()

            val result = manager.refreshSession()

            assertEquals(IdentityResult.Failure(IdentityFailure.Unauthorized), result)
            assertNull(storage.credentials)
            assertEquals(1, storage.clearCount)
            assertEquals(DeviceIdentityState.RePairingRequired, manager.state.value)
            assertEquals(CapabilityState.Empty, manager.capabilities.value)
            assertTrue(erasureCompleted)
        }

    @Test
    fun local_sign_out_clears_only_local_authorization() =
        runTest {
            var erasureCalls = 0
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api = FakePlatformIdentityApi()
            val manager =
                DeviceSessionManager(api, storage) {
                    erasureCalls += 1
                    true
                }
            manager.restore()

            manager.signOut()

            assertNull(storage.credentials)
            assertEquals(1, storage.clearCount)
            assertEquals(DeviceIdentityState.SignedOut, manager.state.value)
            assertEquals(CapabilityState.Empty, manager.capabilities.value)
            assertEquals(0, api.refreshCount)
            assertEquals(0, api.recoveryCount)
            assertEquals(0, erasureCalls)
        }

    @Test
    fun capability_discovery_exposes_only_fresh_known_availability() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults +=
                        IdentityResult.Success(
                            capabilityDocument(
                                names = arrayOf("content.submit", "unknown.future"),
                                staleServices = setOf("social"),
                            ),
                        )
                }
            val manager = DeviceSessionManager(api, storage)

            manager.restore()

            val snapshot = assertIs<CapabilityState.Ready>(manager.capabilities.value).snapshot
            assertEquals(setOf("content.submit", "unknown.future"), snapshot.names)
            assertEquals(setOf("social"), snapshot.staleServices)
            assertTrue(manager.isCapabilityAvailable(MobileCapability.ContentSubmit))
            assertFalse(manager.isCapabilityAvailable(MobileCapability.Search))
        }

    @Test
    fun failed_capability_refresh_keeps_context_but_fails_closed() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("content.submit")))
                    capabilityResults += IdentityResult.Failure(IdentityFailure.Unavailable(retryable = true))
                }
            val manager = DeviceSessionManager(api, storage)
            manager.restore()

            manager.refreshCapabilities()

            val stale = assertIs<CapabilityState.Stale>(manager.capabilities.value)
            assertEquals(setOf("content.submit"), stale.snapshot?.names)
            assertFalse(manager.isCapabilityAvailable(MobileCapability.ContentSubmit))
        }

    @Test
    fun recovered_session_replaces_capability_cache() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("content.submit")))
                    refreshResults += IdentityResult.Failure(IdentityFailure.Uncertain)
                    recoveryResults +=
                        IdentityResult.Success(
                            RecoveredSession(
                                userId = "user-1",
                                deviceId = "device-1",
                                session = sessionCredentials(),
                            ),
                        )
                    capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("search")))
                }
            val manager = DeviceSessionManager(api, storage)
            manager.restore()
            assertTrue(manager.isCapabilityAvailable(MobileCapability.ContentSubmit))

            manager.refreshSession()

            val snapshot = assertIs<CapabilityState.Ready>(manager.capabilities.value).snapshot
            assertEquals(setOf("search"), snapshot.names)
            assertFalse(manager.isCapabilityAvailable(MobileCapability.ContentSubmit))
            assertTrue(manager.isCapabilityAvailable(MobileCapability.Search))
        }

    @Test
    fun capability_unauthorized_rotates_once_and_retries_with_replacement_access() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults += IdentityResult.Failure(IdentityFailure.Unauthorized)
                    refreshResults += IdentityResult.Success(sessionCredentials())
                    capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("search")))
                }
            val manager = DeviceSessionManager(api, storage)

            manager.restore()

            assertEquals(1, api.refreshCount)
            assertEquals(0, api.recoveryCount)
            assertEquals(listOf("access-old", "access-next"), api.presentedAccessTokens)
            assertTrue(manager.isCapabilityAvailable(MobileCapability.Search))
        }

    @Test
    fun restart_with_consumed_refresh_marker_recovers_without_replay() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials().copy(refreshTokenUsable = false))
            val api =
                FakePlatformIdentityApi().apply {
                    recoveryResults +=
                        IdentityResult.Success(
                            RecoveredSession(
                                userId = "user-1",
                                deviceId = "device-1",
                                session = sessionCredentials(),
                            ),
                        )
                }
            val manager = DeviceSessionManager(api, storage)

            manager.restore()

            assertEquals(0, api.refreshCount)
            assertEquals(1, api.recoveryCount)
            assertEquals("refresh-next", storage.credentials?.refreshToken)
            assertEquals(true, storage.credentials?.refreshTokenUsable)
        }

    @Test
    fun failed_new_pairing_keeps_the_working_credentials_and_capabilities() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    capabilityResults += IdentityResult.Success(capabilityDocument(names = arrayOf("search")))
                    pairResult = IdentityResult.Failure(IdentityFailure.PairingRefused)
                }
            val manager = DeviceSessionManager(api, storage)
            manager.restore()

            val result = manager.pair("https://other.example", "code", null)

            assertEquals(IdentityResult.Failure(IdentityFailure.PairingRefused), result)
            assertEquals(PAIRED, manager.state.value)
            assertTrue(manager.isCapabilityAvailable(MobileCapability.Search))
            assertEquals(
                "access-old",
                assertIs<IdentityResult.Success<Authorization>>(manager.currentAuthorization()).value.accessToken,
            )
        }

    @Test
    fun new_pairing_that_cannot_be_stored_keeps_the_working_credentials() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    pairResult = IdentityResult.Success(deviceCredentials(accessToken = "access-other"))
                }
            val manager = DeviceSessionManager(api, storage)
            manager.restore()
            storage.saveFails = true

            val result = manager.pair("https://platform.example", "code", null)

            assertEquals(IdentityResult.Failure(IdentityFailure.SecureStorage), result)
            assertEquals(PAIRED, manager.state.value)
            assertEquals(
                "access-old",
                assertIs<IdentityResult.Success<Authorization>>(manager.currentAuthorization()).value.accessToken,
            )
        }

    @Test
    fun temporary_refresh_and_recovery_failure_keeps_the_device_paired_until_recovery_works() =
        runTest {
            listOf(IdentityFailure.Uncertain, IdentityFailure.Unavailable(retryable = true)).forEach { failure ->
                val storage = MemoryCredentialStorage(deviceCredentials())
                val api =
                    FakePlatformIdentityApi().apply {
                        refreshResults += IdentityResult.Failure(failure)
                        recoveryResults += IdentityResult.Failure(failure)
                        recoveryResults +=
                            IdentityResult.Success(RecoveredSession("user-1", "device-1", sessionCredentials()))
                    }
                val manager = DeviceSessionManager(api, storage)
                manager.restore()

                assertEquals(IdentityResult.Failure(failure), manager.refreshSession())
                assertEquals(PAIRED, manager.state.value)
                assertEquals("root-secret", storage.credentials?.deviceSecret)

                val next = assertIs<IdentityResult.Success<Authorization>>(manager.refreshSession())
                assertEquals("access-next", next.value.accessToken)
                assertEquals(1, api.refreshCount)
                assertEquals(2, api.recoveryCount)
            }
        }

    @Test
    fun offline_restart_with_a_spent_refresh_credential_stays_paired_without_capabilities() =
        runTest {
            val api =
                FakePlatformIdentityApi().apply {
                    recoveryResults += IdentityResult.Failure(IdentityFailure.Uncertain)
                }
            val manager =
                DeviceSessionManager(api, MemoryCredentialStorage(deviceCredentials().copy(refreshTokenUsable = false)))

            manager.restore()

            assertEquals(PAIRED, manager.state.value)
            assertEquals(CapabilityState.Stale(null), manager.capabilities.value)
        }

    @Test
    fun failed_erasure_after_revocation_is_a_visible_state_without_authorization() =
        runTest {
            val storage = MemoryCredentialStorage(deviceCredentials())
            val api =
                FakePlatformIdentityApi().apply {
                    refreshResults += IdentityResult.Failure(IdentityFailure.Unauthorized)
                    recoveryResults += IdentityResult.Failure(IdentityFailure.Unauthorized)
                }
            val manager = DeviceSessionManager(api, storage) { false }
            manager.restore()

            assertEquals(IdentityResult.Failure(IdentityFailure.Unauthorized), manager.refreshSession())

            assertEquals(DeviceIdentityState.ErasureIncomplete, manager.state.value)
            assertEquals(CapabilityState.Empty, manager.capabilities.value)
            assertEquals(
                IdentityResult.Failure(IdentityFailure.Unauthorized),
                manager.currentAuthorization(),
            )
            // The next start finds the credentials, proves the revocation again and repeats the erasure.
            assertEquals(false, storage.credentials?.refreshTokenUsable)
        }
}

private val PAIRED =
    DeviceIdentityState.Paired(
        origin = "https://platform.example",
        userId = "user-1",
        deviceId = "device-1",
    )

private fun githubService(vararg actions: String) =
    ServiceCapabilities(
        document =
            buildJsonObject {
                put("repository_preview", true)
                put("repository_actions", buildJsonArray { actions.forEach { add(JsonPrimitive(it)) } })
            },
        service = "github",
        stale = false,
        observedAt = "2026-08-29T12:00:00Z",
    )
