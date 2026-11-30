package com.sally.editor

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileFilter

/** Penyimpanan proyek (JSON), thumbnail (PNG), dan salinan media di folder internal app. */
object ProjectStore {
    fun projectsDir(ctx: Context): File = File(ctx.filesDir, "projects").apply { mkdirs() }
    fun mediaDir(ctx: Context): File = File(ctx.filesDir, "media").apply { mkdirs() }
    fun thumbFile(ctx: Context, id: String): File = File(projectsDir(ctx), "$id.png")

    fun save(ctx: Context, p: Project) {
        File(projectsDir(ctx), "${p.id}.json").writeText(p.toJson().toString())
    }

    fun loadAll(ctx: Context): List<Project> {
        val files = projectsDir(ctx).listFiles(FileFilter { it.name.endsWith(".json") }) ?: return emptyList()
        return files.mapNotNull { f -> runCatching { JSONObject(f.readText()).toProject() }.getOrNull() }
    }
}

private fun Project.toJson(): JSONObject {
    val arr = JSONArray()
    layers.forEach { arr.put(it.toJson()) }
    return JSONObject()
        .put("id", id)
        .put("title", title)
        .put("aspect", aspect.name)
        .put("fps", fps)
        .put("updatedAt", updatedAt)
        .put("layers", arr)
}

private fun Layer.toJson(): JSONObject {
    val arr = JSONArray()
    clips.forEach { arr.put(it.toJson()) }
    return JSONObject()
        .put("id", id)
        .put("name", name)
        .put("type", type.name)
        .put("visible", visible)
        .put("clips", arr)
}

private fun Clip.toJson(): JSONObject {
    val fx = JSONObject()
    effects.forEach { (k, v) -> fx.put(k.name, v.toDouble()) }
    return JSONObject()
        .put("id", id)
        .put("uri", uri)
        .put("name", name)
        .put("startMs", startMs)
        .put("inMs", inMs)
        .put("durationMs", durationMs)
        .put("width", width)
        .put("height", height)
        .put("kind", kind.name)
        .put("muted", muted)
        .put("effects", fx)
}

private fun JSONObject.toProject(): Project {
    val arr = getJSONArray("layers")
    return Project(
        id = getString("id"),
        title = getString("title"),
        aspect = AspectRatio.valueOf(getString("aspect")),
        fps = getInt("fps"),
        updatedAt = optLong("updatedAt", 0L),
        layers = (0 until arr.length()).map { arr.getJSONObject(it).toLayer() }
    )
}

private fun JSONObject.toLayer(): Layer {
    val arr = getJSONArray("clips")
    return Layer(
        id = getString("id"),
        name = getString("name"),
        type = MediaType.valueOf(getString("type")),
        visible = optBoolean("visible", true),
        clips = (0 until arr.length()).map { arr.getJSONObject(it).toClip() }
    )
}

private fun JSONObject.toClip(): Clip {
    val fx = mutableMapOf<EffectKind, Float>()
    val fxObj = optJSONObject("effects")
    if (fxObj != null) {
        val keys = fxObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            runCatching { EffectKind.valueOf(k) }.getOrNull()?.let { fx[it] = fxObj.getDouble(k).toFloat() }
        }
    }
    return Clip(
        id = getString("id"),
        uri = getString("uri"),
        name = getString("name"),
        startMs = getLong("startMs"),
        inMs = getLong("inMs"),
        durationMs = getLong("durationMs"),
        width = getInt("width"),
        height = getInt("height"),
        kind = MediaType.valueOf(getString("kind")),
        muted = optBoolean("muted", false),
        effects = fx
    )
}
