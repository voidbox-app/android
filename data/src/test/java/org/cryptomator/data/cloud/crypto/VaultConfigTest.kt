package org.cryptomator.data.cloud.crypto

import org.cryptomator.domain.KeyLoadingStrategy
import org.cryptomator.domain.UnverifiedVaultConfig
import org.cryptomator.domain.exception.vaultconfig.UnsupportedKeyLoadingStrategyException
import org.cryptomator.domain.exception.vaultconfig.VaultConfigLoadException
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.URI
import java.util.Base64

internal class VaultConfigTest {

	@ParameterizedTest
	@ValueSource(
		strings = [
			// full hub header
			"{\"kid\":\"hub+https://hub.example.com/api/vaults/123\",\"alg\":\"ES384\",\"hub\":{\"clientId\":\"client\",\"authEndpoint\":\"https://hub.example.com/auth\",\"tokenEndpoint\":\"https://hub.example.com/token\",\"apiBaseUrl\":\"https://hub.example.com/api\"}}",
			// no hub header
			"{\"kid\":\"hub+http://hub.example.com/api/vaults/123\",\"alg\":\"ES384\"}",
			// hub header that is not an object
			"{\"kid\":\"hub+https://hub.example.com/api/vaults/123\",\"alg\":\"ES384\",\"hub\":\"broken\"}",
			// hub header with wrong types and an invalid address
			"{\"kid\":\"hub+https://hub.example.com/api/vaults/123\",\"alg\":\"ES384\",\"hub\":{\"clientId\":1,\"authEndpoint\":\"http://[broken\"}}",
			// mixed case
			"{\"kid\":\"HUB+https://hub.example.com/api/vaults/123\",\"alg\":\"ES384\"}",
			"{\"kid\":\"MasterkeyFile:masterkey.cryptomator\",\"alg\":\"HS256\"}",
			// unknown prefix
			"{\"kid\":\"foo:bar\",\"alg\":\"HS256\"}"
		]
	)
	fun testKeyIdOtherThanMasterkeyFileIsNotSupported(header: String) {
		assertThrows(UnsupportedKeyLoadingStrategyException::class.java) { VaultConfig.decode(unsignedToken(header)) }
	}

	@Test
	fun testInvalidKeyIdUriFailsToLoad() {
		assertThrows(VaultConfigLoadException::class.java) { VaultConfig.decode(unsignedToken("{\"kid\":\"masterkeyfile:master key\",\"alg\":\"HS256\"}")) }
	}

	@Test
	fun testMasterkeyFileConfig() {
		val token =
			"eyJraWQiOiJtYXN0ZXJrZXlmaWxlOm1hc3RlcmtleS5jcnlwdG9tYXRvciIsImFsZyI6IkhTMjU2IiwidHlwIjoiSldUIn0.eyJqdGkiOiIiLCJmb3JtYXQiOjgsImNpcGhlckNvbWJvIjoiU0lWX0dDTSIsInNob3J0ZW5pbmdUaHJlc2hvbGQiOjIyMH0.HHMkCqK-kFv_TXAhrzgp8vuPhws_2NswhaAHB9hkKBs"

		val config = VaultConfig.decode(token)

		assertEquals(UnverifiedVaultConfig::class.java, config.javaClass)
		assertEquals(KeyLoadingStrategy.MASTERKEY, config.keyLoadingStrategy())
		assertEquals(URI.create("masterkeyfile:masterkey.cryptomator"), config.keyId)
		assertEquals(8, config.vaultFormat)
		assertEquals(token, config.jwt)
	}

	private fun unsignedToken(header: String): String {
		val encoder = Base64.getUrlEncoder().withoutPadding()
		return encoder.encodeToString(header.toByteArray()) + "." + encoder.encodeToString("{\"format\":8}".toByteArray()) + ".c2lnbmF0dXJl"
	}
}
