package dev.fonebrew.ui.develop

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import dev.fonebrew.FonebrewApp
import dev.fonebrew.domain.gitcore.Identity
import dev.fonebrew.domain.runtime.recipes.FixtureSource
import dev.fonebrew.domain.runtime.recipes.RecipeCatalog
import dev.fonebrew.domain.runtime.recipes.RecipeProjects
import dev.fonebrew.domain.runtime.recipes.StepKind
import kotlinx.coroutines.launch

/** Reads a recipe's fixture project out of the app's assets (`assets/recipes/<fixture>/…`). */
fun androidFixtureSource(context: android.content.Context) = FixtureSource { fixture ->
    val out = LinkedHashMap<String, ByteArray>()
    fun walk(dir: String, rel: String) {
        for (name in context.assets.list(dir).orEmpty()) {
            val child = "$dir/$name"; val r = if (rel.isEmpty()) name else "$rel/$name"
            if (context.assets.list(child).orEmpty().isNotEmpty()) walk(child, r) else out[r] = context.assets.open(child).use { it.readBytes() }
        }
    }
    walk("recipes/$fixture", "")
    out
}

/**
 * Saved recipes for Termux: pick one, create its example project (a git repository with one commit
 * from a neutral fixture identity — never yours), then run its steps. A step just fills the command
 * field and starts the normal guarded run; the environment (virtualenv, cargo target, npm prefix) lives in
 * a per-project directory that outlives each run. Which tools Termux really has is checked by the
 * capability check, not assumed from this list. Package installs and compiler behaviour are owner-verified.
 */
@Composable
fun RecipesSection(termuxReady: Boolean, onRunStep: (command: String) -> Unit, onMessage: (String) -> Unit) {
    val container = (LocalContext.current.applicationContext as FonebrewApp).container
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Int?>(null) }
    dev.fonebrew.ui.rooms.SettingsLink("Recipes", { open = !open }, if (open) "Hide" else "Python, TypeScript, C, Rust")
    if (!open) return
    if (!termuxReady) Hint("Recipes run in Termux. Choose Termux above (install it first if it isn't there).")
    RecipeCatalog.all.forEach { r ->
        Spacer(Modifier.height(6.dp))
        Text(r.title, style = MaterialTheme.typography.labelLarge)
        Hint(r.summary)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            WireButton("Create example project", onClick = {
                scope.launch {
                    runCatching {
                        val rec = container.projectRegistry.reserve("${r.id}-example", null)
                        val dir = container.projectRegistry.directoryOf(rec).also { it.mkdirs() }
                        RecipeProjects.materialize(container.projectWorkspace(rec), r, androidFixtureSource(context))
                        container.projectGit.initWithCommit(dir.absolutePath, "Example project: ${r.title}", Identity("Fonebrew example", "example@fonebrew.invalid"))
                        container.projectRegistry.commit(rec)
                        onMessage("Created ${rec.name}. Select it under Project, then run a step.")
                    }.onFailure { onMessage("Could not create the example: ${it.message}") }
                }
            })
            r.steps.forEach { s ->
                WireButton(s.label, enabled = termuxReady, onClick = { onRunStep(s.command); if (s.kind == StepKind.SERVE) preview = s.port })
            }
        }
    }
    preview?.let { port ->
        Spacer(Modifier.height(6.dp))
        Hint("Serving on 127.0.0.1:$port once the step is running (this phone only).")
        WireButton("Open preview", onClick = { onMessage("Opening http://127.0.0.1:$port/public/index.html"); previewOpen = port })
        WireButton("Close preview", onClick = { preview = null; previewOpen = null })
    }
    previewOpen?.let { port -> PreviewDialog(port) { previewOpen = null } }
}

private var previewOpen by mutableStateOf<Int?>(null)

/** An in-app browser for a page this phone serves on loopback only: navigation anywhere else is refused. */
@Composable
private fun PreviewDialog(port: Int, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WireButton("‹ Close", onClick = onDismiss); Text("127.0.0.1:$port", style = MaterialTheme.typography.labelMedium)
                }
                AndroidView(modifier = Modifier.fillMaxSize(), factory = { ctx ->
                    android.webkit.WebView(ctx).apply {
                        settings.javaScriptEnabled = true            // the user's own page, loopback only
                        settings.allowFileAccess = false; settings.allowContentAccess = false
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun shouldOverrideUrlLoading(v: android.webkit.WebView, req: android.webkit.WebResourceRequest): Boolean = req.url.host != "127.0.0.1" && req.url.host != "localhost"
                            override fun shouldInterceptRequest(v: android.webkit.WebView, req: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? =
                                if (req.url.host == "127.0.0.1" || req.url.host == "localhost") null else android.webkit.WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), java.io.ByteArrayInputStream(ByteArray(0)))
                        }
                        loadUrl("http://127.0.0.1:$port/public/index.html")
                    }
                })
            }
        }
    }
}
