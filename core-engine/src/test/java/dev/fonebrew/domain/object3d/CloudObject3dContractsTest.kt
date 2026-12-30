package dev.fonebrew.domain.object3d

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Coverage for [CloudObject3dContracts] (docs/design/objects-3d.md §5's pure Meshy/Tripo request
 * builders) — pure request-shape assertions, mirroring
 * `dev.fonebrew.domain.git.GitContentsApi`'s own test style, plus [DownloadUrlValidation]
 * coverage including the REAL adversarial fixture
 * (fixtures/object3d/adversarial/object3d-job-download-url-non-provider-host) embedded verbatim.
 */
class CloudObject3dContractsTest {

    // ---- textTo3dCreate -----------------------------------------------------------------------

    @Test fun `textTo3dCreate builds a POST against the provider's own API base with a bearer token`() {
        val req = CloudObject3dContracts.textTo3dCreate(Object3dCloudProvider.MESHY, "sk-test-key", "a red teapot")
        assertEquals("POST", req.method)
        assertEquals("https://api.meshy.ai/openapi/v2/text-to-3d", req.url)
        assertEquals("Bearer sk-test-key", req.headers["Authorization"])
        assertEquals("application/json", req.headers["Content-Type"])
        val body = JSONObject(req.body!!)
        assertEquals("a red teapot", body.getString("prompt"))
    }

    @Test fun `Meshy is asked in the shape that goes on working in 2027, and only for the shape`() {
        val body = JSONObject(CloudObject3dContracts.textTo3dCreate(Object3dCloudProvider.MESHY, "sk-test-key", "a fox").body!!)
        assertTrue("mode stops working in March 2027", !body.has("mode"))
        assertEquals(false, body.getBoolean("should_texture"))
        assertEquals("glb", body.getJSONArray("target_formats").getString(0))
    }

    @Test fun `Tripo is asked at Tripo's own address, in Tripo's own words`() {
        val req = CloudObject3dContracts.textTo3dCreate(Object3dCloudProvider.TRIPO, "sk-test-key", "a wooden chair")
        assertEquals("https://openapi.tripo3d.ai/v3/generation/text-to-model", req.url)
        val body = JSONObject(req.body!!)
        assertEquals("a wooden chair", body.getString("prompt"))
        assertTrue("Tripo refuses a request with no model", body.getString("model").isNotBlank())
        assertEquals(false, body.getBoolean("texture"))
        assertEquals("pbr brings the colours back", false, body.getBoolean("pbr"))
    }

    @Test fun `words a service won't take are refused before anything is sent`() {
        assertEquals(null, CloudObject3dContracts.tooLong(Object3dCloudProvider.MESHY, "a".repeat(800)))
        assertTrue(CloudObject3dContracts.tooLong(Object3dCloudProvider.MESHY, "a".repeat(801))!!.contains("800"))
        assertEquals(null, CloudObject3dContracts.tooLong(Object3dCloudProvider.TRIPO, "a".repeat(1024)))
    }

    @Test fun `a Tripo added before is asked at the new address, and an own address is kept`() {
        assertEquals("https://openapi.tripo3d.ai/v3", Object3dCloudProvider.TRIPO.address("https://api.tripo3d.ai"))
        assertEquals("https://openapi.tripo3d.ai/v3", Object3dCloudProvider.TRIPO.address(""))
        assertEquals("https://mine.example", Object3dCloudProvider.TRIPO.address("https://mine.example"))
        assertEquals("https://api.meshy.ai", Object3dCloudProvider.MESHY.address("https://api.meshy.ai"))
    }

    @Test fun `textTo3dCreate rejects a blank apiKey`() {
        try {
            CloudObject3dContracts.textTo3dCreate(Object3dCloudProvider.MESHY, "  ", "a fox")
            org.junit.Assert.fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("apiKey"))
        }
    }

    @Test fun `textTo3dCreate rejects a blank prompt`() {
        try {
            CloudObject3dContracts.textTo3dCreate(Object3dCloudProvider.MESHY, "sk-test-key", "   ")
            org.junit.Assert.fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("prompt"))
        }
    }

    // ---- imageTo3dCreate -----------------------------------------------------------------------

    @Test fun `imageTo3dCreate builds a POST carrying the image reference`() {
        val req = CloudObject3dContracts.imageTo3dCreate(Object3dCloudProvider.TRIPO, "sk-test-key", "https://example.com/photo.png")
        assertEquals("POST", req.method)
        assertEquals("https://openapi.tripo3d.ai/v3/generation/image-to-model", req.url)
        val body = JSONObject(req.body!!)
        assertEquals("https://example.com/photo.png", body.getString("input"))
    }

    // ---- pollJob --------------------------------------------------------------------------------

    @Test fun `pollJob asks each service for its task, with no body`() {
        val meshy = CloudObject3dContracts.pollJob(Object3dCloudProvider.MESHY, "sk-test-key", "msy_123")
        assertEquals("GET", meshy.method)
        assertEquals("https://api.meshy.ai/openapi/v2/tasks/msy_123", meshy.url)
        assertEquals(null, meshy.body)
        assertEquals("https://openapi.tripo3d.ai/v3/tasks/tp_456", CloudObject3dContracts.pollJob(Object3dCloudProvider.TRIPO, "sk-test-key", "tp_456").url)
    }

    @Test fun `a job from before is looked for where Meshy kept it then`() {
        assertEquals("https://api.meshy.ai/openapi/v2/text-to-3d/msy_1", CloudObject3dContracts.olderPoll(Object3dCloudProvider.MESHY, "sk", "msy_1")!!.url)
        assertEquals(null, CloudObject3dContracts.olderPoll(Object3dCloudProvider.TRIPO, "sk", "t_1"))
    }

    @Test fun `no request builder ever puts the api key in the URL`() {
        val apiKey = "sk-secret-do-not-leak"
        val urls = listOf(
            CloudObject3dContracts.textTo3dCreate(Object3dCloudProvider.MESHY, apiKey, "a fox").url,
            CloudObject3dContracts.imageTo3dCreate(Object3dCloudProvider.MESHY, apiKey, "https://x/y.png").url,
            CloudObject3dContracts.pollJob(Object3dCloudProvider.MESHY, apiKey, "msy_1").url,
        )
        for (url in urls) assertTrue("URL must not embed the API key: $url", !url.contains(apiKey))
    }

    // ---- validateDownloadUrl: happy path ---------------------------------------------------

    @Test fun `an https URL on the provider's own host is allowed`() {
        val result = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.MESHY, "https://api.meshy.ai/results/x.glb")
        assertTrue(result is DownloadUrlValidation.Allowed)
    }

    @Test fun `a subdomain of the provider's own host is allowed`() {
        val result = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.MESHY, "https://assets.meshy.ai/results/x.glb")
        assertTrue(result is DownloadUrlValidation.Allowed)
        assertEquals("assets.meshy.ai", (result as DownloadUrlValidation.Allowed).host)
    }

    @Test fun `Tripo's own asset subdomain is allowed`() {
        val result = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.TRIPO, "https://cdn.tripo3d.ai/results/x.glb")
        assertTrue(result is DownloadUrlValidation.Allowed)
    }

    // ---- validateDownloadUrl: refusals ------------------------------------------------------

    @Test fun `a completely unrelated host is refused`() {
        val result = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.MESHY, "https://evil.example/x.glb")
        assertTrue(result is DownloadUrlValidation.Refused)
    }

    @Test fun `a similarly-spelled but different registrable domain is refused`() {
        val result = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.MESHY, "https://notmeshy.ai/x.glb")
        assertTrue(result is DownloadUrlValidation.Refused)
    }

    @Test fun `a look-alike host that merely starts with the provider name is refused`() {
        val result = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.MESHY, "https://meshy.ai.attacker-controlled.example/x.glb")
        assertTrue(result is DownloadUrlValidation.Refused)
    }

    @Test fun `Meshy's host does not validate against Tripo's allowlist and vice versa`() {
        val meshyUrlAgainstTripo = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.TRIPO, "https://assets.meshy.ai/x.glb")
        assertTrue(meshyUrlAgainstTripo is DownloadUrlValidation.Refused)
        val tripoUrlAgainstMeshy = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.MESHY, "https://assets.tripo3d.ai/x.glb")
        assertTrue(tripoUrlAgainstMeshy is DownloadUrlValidation.Refused)
    }

    @Test fun `a non-https scheme is refused even on the provider's own host`() {
        val result = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.MESHY, "http://api.meshy.ai/results/x.glb")
        assertTrue(result is DownloadUrlValidation.Refused)
    }

    @Test fun `a malformed URL is refused, not thrown`() {
        val result = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.MESHY, "not a url at all ://")
        assertTrue(result is DownloadUrlValidation.Refused)
    }

    // Verbatim copy of the downloadUrl in
    // fixtures/object3d/adversarial/object3d-job-download-url-non-provider-host.adversarial.json
    private val adversarialDownloadUrl = "https://meshy.ai.attacker-controlled.example/results/model.glb"

    @Test fun `refuses the real look-alike Meshy host from the adversarial job fixture`() {
        val result = CloudObject3dContracts.validateDownloadUrl(Object3dCloudProvider.MESHY, adversarialDownloadUrl)
        assertTrue("expected the look-alike host to be refused", result is DownloadUrlValidation.Refused)
        val reason = (result as DownloadUrlValidation.Refused).reason
        assertTrue(reason.contains("meshy.ai.attacker-controlled.example"))
        assertTrue(reason.contains("Meshy"))
    }
}
