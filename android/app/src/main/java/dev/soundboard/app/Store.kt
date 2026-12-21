package dev.soundboard.app

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The app's process-wide owner of sounds, settings and playback, shared by the screen and the widget. */
class SoundboardApp : Application() {
    lateinit var store: Store
        private set

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
    }
}

val Context.store: Store get() = (applicationContext as SoundboardApp).store

/** All calls are made on the main thread. */
class Store(private val app: Application) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val repo = Repository(app)
    private val engine = SoundEngine(app, scope)

    private val _sounds = MutableStateFlow(repo.loadSounds())
    val sounds: StateFlow<List<Sound>> = _sounds

    private val _settings = MutableStateFlow(repo.loadSettings())
    val settings: StateFlow<AppSettings> = _settings

    val playing: StateFlow<Map<String, PlayInfo>> = engine.playing

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private var saveJob: Job? = null
    private val analysisCache = HashMap<String, Analysis>()

    init {
        engine.master = _settings.value.masterVolume
        engine.lowLatency = _settings.value.lowLatency
        scope.launch {
            delay(300)
            _sounds.value.forEach { engine.prime(it, repo.file(it)) }
        }
        // Keep home-screen widgets in step with the board and with what's playing.
        scope.launch {
            combine(_sounds, engine.playing) { s, p -> s to p.keys }.drop(1).collectLatest {
                delay(150)
                runCatching { SoundboardWidget().updateAll(app) }
            }
        }
    }

    fun press(id: String) {
        val s = _sounds.value.firstOrNull { it.id == id } ?: return
        if (!engine.press(s, repo.file(s), _settings.value)) msg("Can't play “${s.name}”")
    }

    /** Waveform and silence for the trim editor, decoded once per sound. */
    suspend fun analysis(s: Sound): Analysis? = analysisCache[s.id]
        ?: withContext(Dispatchers.IO) { Waveform.analyze(repo.file(s).path) }?.also { analysisCache[s.id] = it }

    fun stopAll() = engine.stopAll(_settings.value.fade.ms)

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            _busy.value = true
            val (added, failed) = repo.importUris(uris, _sounds.value.size)
            _busy.value = false
            addAll(added)
            msg(
                when {
                    added.isEmpty() -> "Couldn't read ${if (failed == 1) "that file" else "those files"} as audio"
                    failed > 0 -> "Added ${plural(added.size)}, skipped $failed unreadable"
                    else -> "Added ${plural(added.size)}"
                }
            )
        }
    }

    fun addDemos() {
        scope.launch {
            _busy.value = true
            val added = repo.createDemos(_sounds.value.size)
            _busy.value = false
            addAll(added)
            msg("Added ${plural(added.size)}")
        }
    }

    private fun addAll(added: List<Sound>) {
        if (added.isEmpty()) return
        _sounds.update { it + added }
        persist(now = true)
        added.forEach { engine.prime(it, repo.file(it)) }
    }

    fun updateSound(id: String, change: (Sound) -> Sound) {
        var changed: Sound? = null
        _sounds.update { list -> list.map { if (it.id == id) change(it).also { n -> changed = n } else it } }
        changed?.let(engine::update)
        persist()
    }

    fun move(id: String, delta: Int) {
        _sounds.update { list ->
            val i = list.indexOfFirst { it.id == id }
            val j = i + delta
            if (i < 0 || j !in list.indices) list
            else list.toMutableList().apply { add(j, removeAt(i)) }
        }
        persist(now = true)
    }

    /** Move a sound to a new position (drag and drop in edit mode). */
    fun moveTo(id: String, to: Int) {
        val list = _sounds.value
        val i = list.indexOfFirst { it.id == id }
        if (i < 0 || to !in list.indices || i == to) return
        _sounds.value = list.toMutableList().apply { add(to, removeAt(i)) }
        persist()
    }

    fun delete(id: String) {
        val s = _sounds.value.firstOrNull { it.id == id } ?: return
        engine.remove(id)
        analysisCache.remove(id)
        _sounds.update { list -> list.filter { it.id != id } }
        persist(now = true)
        scope.launch(Dispatchers.IO) { repo.delete(s) }
        msg("Deleted “${s.name}”")
    }

    fun deleteAll() {
        val all = _sounds.value
        all.forEach { engine.remove(it.id) }
        _sounds.value = emptyList()
        persist(now = true)
        scope.launch(Dispatchers.IO) { all.forEach(repo::delete) }
        msg("All sounds removed")
    }

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        val s = change(_settings.value)
        _settings.value = s
        engine.master = s.masterVolume
        if (engine.lowLatency != s.lowLatency) {
            engine.lowLatency = s.lowLatency
            _sounds.value.forEach { engine.prime(it, repo.file(it)) }
        }
        repo.saveSettings(s)
    }

    /** Write any pending change now (called when the app goes to the background). */
    fun flush() {
        if (saveJob?.isActive == true) {
            saveJob?.cancel()
            val snapshot = _sounds.value
            scope.launch(Dispatchers.IO) { repo.saveSounds(snapshot) }
        }
    }

    private fun persist(now: Boolean = false) {
        saveJob?.cancel()
        val snapshot = _sounds.value
        saveJob = scope.launch(Dispatchers.IO) {
            if (!now) delay(300)
            repo.saveSounds(snapshot)
        }
    }

    private fun msg(m: String) {
        _messages.tryEmit(m)
    }

    private fun plural(n: Int) = if (n == 1) "1 sound" else "$n sounds"
}
