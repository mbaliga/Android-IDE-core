package dev.fonebrew.ui

import dev.fonebrew.data.Object3dNodeMeta
import dev.fonebrew.domain.Role
import dev.fonebrew.domain.tree.Conversations
import dev.fonebrew.ui.chatharness.ChatHarness
import dev.fonebrew.ui.chatharness.ECHO_A
import dev.fonebrew.ui.chatharness.MainDispatcherRule
import dev.fonebrew.ui.chatharness.VISION_SPEC
import dev.fonebrew.ui.chatharness.observe
import dev.fonebrew.ui.chatharness.ofRole
import dev.fonebrew.ui.chatharness.seedNode
import dev.fonebrew.ui.chatharness.settle
import dev.fonebrew.ui.chatharness.toks
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File

/**
 * Pending-photo (vision) refusal and the image / 3D turn routing, at the decision level. The pixel
 * work (BitmapFactory downscale, the SD and cloud image engines, cloud 3D) cannot run on the JVM and
 * is on the owner-verified list in docs/testing/chatviewmodel-harness.md.
 */
class ChatViewModelVisionAndMediaTest {
    @get:Rule val main = MainDispatcherRule()

    private val photo = byteArrayOf(1, 2, 3)

    // ── vision refusal ───────────────────────────────────────────────────────

    @Test fun `a photo on a vision-blind model is refused with a stated reason and nothing is sent or inserted`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        val vm = h.newViewModel(); observe(vm); settle()
        vm.addPendingAttachmentFromBytes(photo); settle()

        vm.send("what is this?"); settle()

        assertEquals("Echo A (dev) can't see images. Switch model or remove the photo.", vm.uiState.value.error)
        assertTrue("the words go back to the box", !vm.givenBack.value.isNullOrBlank())
        assertTrue(h.nodes().isEmpty())
        assertEquals(0, h.echoA.generateCalls)
        assertTrue("never even loaded the model", h.echoA.loads.isEmpty())
        assertEquals("the photo stays so the user can switch model", 1, vm.pendingAttachments.value.size)
    }

    @Test fun `after switching to a sighted model the same photo is attached to the user node and cleared`() = runTest(main.dispatcher) {
        val h = ChatHarness(specs = listOf(ECHO_A, VISION_SPEC))
        h.extraEngines.getValue(VISION_SPEC.id).script = toks("a cat")
        val vm = h.newViewModel(); observe(vm); settle()
        vm.addPendingAttachmentFromBytes(photo); settle()
        vm.send("what is this?"); settle()
        assertTrue(h.nodes().isEmpty())

        vm.switchModel(VISION_SPEC.id); settle()
        vm.send("what is this?"); settle()

        val user = h.nodes().ofRole(Role.USER).single()
        val attached = user.metadata[Conversations.ATTACHMENTS_KEY]
        assertNotNull(attached)
        assertTrue("the stored photo path travels with the node", attached!!.contains("photo-1.jpg"))
        assertTrue(vm.pendingAttachments.value.isEmpty())
        assertEquals("a cat", h.nodes().ofRole(Role.ASSISTANT).single().content)
    }

    @Test fun `asking again about a photo with a model that can't see it is refused, and the answer that is there stays`() = runTest(main.dispatcher) {
        val h = ChatHarness(specs = listOf(VISION_SPEC, ECHO_A))
        h.extraEngines.getValue(VISION_SPEC.id).script = toks("a cat")
        val vm = h.newViewModel(); observe(vm); settle()
        vm.switchModel(VISION_SPEC.id); settle()
        vm.addPendingAttachmentFromBytes(photo); settle()
        vm.send("what is this?"); settle()

        vm.switchModel(ECHO_A.id); settle()
        vm.tryAgain(h.nodes().ofRole(Role.ASSISTANT).single().id); settle()

        assertTrue(vm.uiState.value.error!!.contains("can't see pictures"))
        assertEquals(0, h.echoA.generateCalls)
        assertEquals(listOf("a cat"), h.nodes().ofRole(Role.ASSISTANT).map { it.content })
    }

    @Test fun `a model that can't see is told that there was a photo earlier`() = runTest(main.dispatcher) {
        val h = ChatHarness(specs = listOf(VISION_SPEC, ECHO_A))
        val sees = h.extraEngines.getValue(VISION_SPEC.id).also { it.script = toks("a cat") }
        val vm = h.newViewModel(); observe(vm); settle()
        vm.switchModel(VISION_SPEC.id); settle()
        vm.addPendingAttachmentFromBytes(photo); settle()
        vm.send("what is this?"); settle()
        vm.switchModel(ECHO_A.id); settle()
        h.echoA.script = toks("hm"); vm.send("what colour is it?"); settle()

        assertEquals("what is this?", sees.prompts.last().last().content)
        assertEquals("what is this?" + ChatViewModel.UNSEEN, h.echoA.prompts.last().first { it.role == Role.USER }.content)
        assertEquals("what colour is it?", h.echoA.prompts.last().last().content)
        assertEquals("the chat keeps the words as they were", "what is this?", h.nodes().ofRole(Role.USER).first().content)
    }

    @Test fun `removing a pending photo drops it and deletes its stored file`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        val vm = h.newViewModel(); observe(vm); settle()
        vm.addPendingAttachmentFromBytes(photo); settle()
        val pending = vm.pendingAttachments.value.single()
        assertTrue(File(pending.path).exists())

        vm.removePendingAttachment(pending.id); settle()

        assertTrue(vm.pendingAttachments.value.isEmpty())
        assertFalse(File(pending.path).exists())
    }

    @Test fun `a photo whose decode fails is not added, so nothing phantom can ride a send`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        // The real (un-seamed) downscaler: BitmapFactory is not available on the JVM, which the
        // production code treats exactly like an undecodable file (runCatching -> null).
        val vm = h.newViewModel(realPhotoDecode = true); observe(vm); settle()

        vm.addPendingAttachmentFromBytes(photo); settle()

        assertTrue(vm.pendingAttachments.value.isEmpty())
    }

    // ── image mode ───────────────────────────────────────────────────────────

    @Test fun `image mode with no image model and no keyed provider says so and inserts nothing`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        val vm = h.newViewModel(); observe(vm); settle()
        vm.setComposerMode(ComposerMode.IMAGE)

        vm.send("a red fox"); settle()

        assertTrue(vm.uiState.value.error!!.startsWith("There is no image model"))
        assertTrue(h.nodes().isEmpty())
        assertEquals(0, h.service.starts)
    }

    @Test fun `image mode refuses a pending photo instead of silently dropping it`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.installSdModel()
        val vm = h.newViewModel(); observe(vm); settle()
        vm.setComposerMode(ComposerMode.IMAGE)
        vm.addPendingAttachmentFromBytes(photo); settle()

        vm.send("a red fox"); settle()

        assertEquals("Making an image doesn't use a photo. Switch mode or remove the photo.", vm.uiState.value.error)
        assertTrue(h.nodes().isEmpty())
        assertEquals(0, h.service.starts)
        assertEquals(1, vm.pendingAttachments.value.size)
    }

    private fun ChatHarness.addImageProvider(id: String = "p1", name: String = "OpenAI") {
        val store = dev.fonebrew.data.ImageProviderStore(context)
        store.upsert(dev.fonebrew.domain.image.ImageProvider(id, name, dev.fonebrew.domain.image.ImageProviderKind.OPENAI_IMAGE, "https://x", "m"), null)
        // The Keystore isn't here to lock a key with, so one is put where the store looks for it.
        context.getSharedPreferences("fonebrew.image.providers", android.content.Context.MODE_PRIVATE).edit().putString("key_$id", "locked").apply()
    }

    @Test fun `a provider with a key is never used until it is picked`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.addImageProvider()
        val vm = h.newViewModel(); observe(vm); settle()

        assertFalse("who makes it has to be asked", vm.startImage())
        vm.setComposerMode(ComposerMode.IMAGE)
        vm.send("a red fox"); settle()

        assertNull(vm.uiState.value.pictureMaker)
        assertEquals("Choose who makes the image first.", vm.uiState.value.error)
        assertEquals("a red fox", vm.givenBack.value)
        assertTrue(h.nodes().isEmpty())
    }

    @Test fun `a picked provider is named, and a chat that has used its limit sends it nothing`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.addImageProvider()
        val vm = h.newViewModel(); observe(vm); settle()
        vm.makeImagesWith(dev.fonebrew.domain.image.PictureMakers.from(dev.fonebrew.data.ImageProviderStore(h.context).providers.value.single())); settle()
        assertEquals("OpenAI" to true, vm.uiState.value.pictureMaker?.let { it.name to it.cloud })
        vm.setChatLimit(dev.fonebrew.domain.cost.ChatLimit(costMinor = 0), everyChat = true); settle()

        vm.send("a red fox"); settle()

        assertTrue(vm.uiState.value.error!!.startsWith("This chat has used what you allowed it"))
        assertTrue(h.nodes().isEmpty())
        assertEquals(0, h.service.starts)
    }

    @Test fun `a new chat doesn't take the picked provider with it`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.addImageProvider()
        val vm = h.newViewModel(); observe(vm); settle()
        vm.makeImagesWith(dev.fonebrew.domain.image.PictureMaker("cloud:p1", "OpenAI", cloud = true)); settle()
        vm.newChat(); settle()
        assertFalse(vm.uiState.value.imageMode)
    }

    // ── 3D object mode ───────────────────────────────────────────────────────

    private val triangleObj = "```object3d\nv 0 0 0\nv 1 0 0\nv 0 1 0\nf 1 2 3\n```"

    @Test fun `while a service still makes an object, asking again isn't offered, as that would pay twice`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.seed(seedNode("q", null, Role.USER, "a chair", 1))
        dev.fonebrew.data.Object3dProviderStore(h.context).keepMaking(dev.fonebrew.data.Object3dProviderStore.Making("p", "job", "q", 1))
        val vm = h.newViewModel(); observe(vm); settle()
        vm.branchFrom("q"); settle()
        assertTrue(vm.uiState.value.beingMade)
        assertFalse(vm.uiState.value.canRegenerate)
    }

    @Test fun `an on-device 3D turn runs the active on-device engine and mints a 3D node under the prompt`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.echoA.script = toks(triangleObj)
        val vm = h.newViewModel(); observe(vm); settle()
        vm.enterObject3dMode(Object3dGenScope.ON_DEVICE)

        vm.send("a triangle"); settle()

        val nodes = h.nodes()
        assertEquals(listOf(Role.USER, Role.ASSISTANT), nodes.map { it.role })
        val node = nodes[1]
        assertEquals(nodes[0].id, node.parentId)
        assertEquals("object3d:on-device", node.modelId)
        assertEquals("ON_DEVICE_GENERATED", node.metadata[Object3dNodeMeta.KEY_SOURCE])
        assertEquals("a triangle", node.metadata[Object3dNodeMeta.KEY_PROMPT])
        assertTrue(File(h.context.filesDir, "objects3d/${node.metadata[Object3dNodeMeta.KEY_FILE]}").exists() ||
            h.context.filesDir.walkTopDown().any { it.name == node.metadata[Object3dNodeMeta.KEY_FILE] })
        assertFalse("the mode exits after a successful turn", vm.uiState.value.object3dMode)
        assertEquals(0, h.cloud.generateCalls)
        assertEquals(listOf("service:start", "service:stop"), h.service.log)
    }

    @Test fun `an on-device 3D failure is an error with the prompt kept and no fabricated model`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.echoA.script = toks("sorry, I cannot draw")
        val vm = h.newViewModel(); observe(vm); settle()
        vm.enterObject3dMode(Object3dGenScope.ON_DEVICE)

        vm.send("a triangle"); settle()

        assertEquals(listOf(Role.USER), h.nodes().map { it.role })
        assertTrue(vm.uiState.value.error!!, vm.uiState.value.error!!.startsWith("The model's answer wasn't a shape that can be drawn."))
        assertTrue("stays in 3D mode so the user can retry", vm.uiState.value.object3dMode)
        assertEquals(GenPhase.IDLE, vm.uiState.value.genPhase)
        assertEquals(1 to 1, h.service.starts to h.service.stops)
        assertEquals("one retry with the reasons, then it gives up", 2, h.echoA.generateCalls)
    }

    @Test fun `a cloud 3D turn with no configured provider is an error and never falls back to the on-device model`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.echoA.script = toks(triangleObj)
        val vm = h.newViewModel(); observe(vm); settle()
        vm.enterObject3dMode(Object3dGenScope.CLOUD)

        vm.send("a triangle"); settle()

        assertEquals(listOf(Role.USER), h.nodes().map { it.role })
        assertTrue(vm.uiState.value.error!!.startsWith("No 3D service is set up"))
        assertEquals("cloud choice never silently becomes on-device", 0, h.echoA.generateCalls)
        assertEquals(1 to 1, h.service.starts to h.service.stops)
    }

    @Test fun `leaving 3D mode through another composer mode stops routing sends to 3D`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.echoA.script = toks("plain")
        val vm = h.newViewModel(); observe(vm); settle()
        vm.enterObject3dMode(Object3dGenScope.ON_DEVICE)
        vm.setComposerMode(ComposerMode.SINGLE)

        vm.send("hello"); settle()

        assertNull(h.nodes().ofRole(Role.ASSISTANT).single().metadata[Object3dNodeMeta.KEY_FILE])
        assertEquals(0, h.service.starts)
    }

    @Test fun `trying a failed 3D object again asks for a 3D object, under the same question`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.echoA.script = toks("sorry, I cannot draw")
        val vm = h.newViewModel(); observe(vm); settle()
        vm.enterObject3dMode(Object3dGenScope.ON_DEVICE)
        vm.send("a triangle"); settle()
        h.echoA.script = toks(triangleObj)

        vm.regenerate(); settle()

        val nodes = h.nodes()
        assertEquals("asked once, answered once", listOf(Role.USER, Role.ASSISTANT), nodes.map { it.role })
        assertTrue(Object3dNodeMeta.isObject3dNode(nodes[1].metadata))
    }

    @Test fun `another go at a picture or an object is never a text answer`() = runTest(main.dispatcher) {
        val h = ChatHarness()
        h.echoA.script = toks(triangleObj)
        val vm = h.newViewModel(); observe(vm); settle()
        vm.enterObject3dMode(Object3dGenScope.ON_DEVICE)
        vm.send("a triangle"); settle()
        val calls = h.echoA.generateCalls

        vm.tryAgain(h.nodes().last().id); settle()

        assertEquals("the mode was left, so it waits to be sent", calls, h.echoA.generateCalls)
        assertEquals("a triangle", vm.givenBack.value)
        assertTrue(vm.uiState.value.object3dMode)
        assertEquals(2, h.nodes().size)

        val image = ChatHarness(); image.addImageProvider()
        val question = dev.fonebrew.ui.chatharness.seedNode("q", null, Role.USER, "a red fox", 1)
        image.repository.insert(question)
        image.repository.insert(dev.fonebrew.ui.chatharness.seedNode("a", "q", Role.ASSISTANT, "", 2).copy(metadata = mapOf(dev.fonebrew.domain.tree.Conversations.IMAGE_KEY to "/gone.png")))
        image.session.setActiveLeafId("a")
        val vm2 = image.newViewModel(); observe(vm2); settle()
        vm2.tryAgain("a"); settle()
        assertEquals("a red fox", vm2.givenBack.value)
        assertTrue(vm2.uiState.value.imageMode)
        assertEquals(0, image.echoA.generateCalls + image.cloud.generateCalls)
    }
}
