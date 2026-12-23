package com.dayz.hud

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

// 외부에서 만든 안내 음성 팩 (만드는 법: docs/voice-pack/README.md).
// zip 안에 clips.tsv (조각<TAB>파일 이름) + 음성 파일. 폰 filesDir/voice/<팩 이름>/ 에 풀어 둠
object VoicePack {
    const val PREF = "voicePack" // 고른 팩 이름. 없으면 폰 TTS
    private const val MAX_BYTES = 200L shl 20 // 압축 폭탄 막기

    fun dir(ctx: Context) = File(ctx.filesDir, "voice")
    fun names(ctx: Context) = dir(ctx).listFiles { f -> f.isDirectory && !f.name.startsWith(".") }?.map { it.name }?.sorted().orEmpty()

    // 빈 줄·#으로 시작하는 줄은 건너뜀
    fun parse(tsv: String): Map<String, String> = tsv.removePrefix("\uFEFF").lines().mapNotNull { l ->
        val p = l.trimEnd('\r').split('\t')
        if (l.isBlank() || l.startsWith("#") || p.size < 2) null else p[0].trim() to p[1].trim()
    }.toMap()

    @Volatile private var cached: Pair<String, Map<String, File>>? = null
    fun clips(ctx: Context, name: String): Map<String, File> {
        cached?.let { if (it.first == name) return it.second }
        val d = File(dir(ctx), name)
        val m = runCatching { parse(File(d, "clips.tsv").readText()) }.getOrDefault(emptyMap())
            .mapValues { File(d, File(it.value).name) }.filterValues { it.isFile }
        cached = name to m
        return m
    }

    // 조각이 모두 있으면 순서대로 파일, 하나라도 없으면 null
    fun files(ctx: Context, name: String, parts: List<String>): List<File>? {
        val m = clips(ctx, name)
        return parts.map { m[it] ?: return null }
    }

    fun coverage(ctx: Context, name: String) = KakaoNaviMapping.voiceClips().count { it in clips(ctx, name) }

    // zip → 팩 이름 (zip 파일 이름). 폴더째 압축해도 되게 경로는 버리고 파일 이름만. 같은 이름이면 덮어씀
    fun import(ctx: Context, zipName: String, input: InputStream): String {
        val name = zipName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9가-힣 _.-]"), "_").trim(' ', '.').ifBlank { "음성 팩" }
        val tmp = File(dir(ctx), ".tmp").apply { deleteRecursively(); mkdirs() }
        var total = 0L
        val buf = ByteArray(64 shl 10)
        ZipInputStream(input).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val n = e.name.substringAfterLast('/').substringAfterLast('\\')
                if (e.isDirectory || n.isEmpty() || n.startsWith(".")) continue
                File(tmp, n).outputStream().use { o ->
                    while (true) {
                        val r = z.read(buf)
                        if (r < 0) break
                        total += r
                        require(total <= MAX_BYTES) { "200MB가 넘어요" }
                        o.write(buf, 0, r)
                    }
                }
            }
        }
        val tsv = File(tmp, "clips.tsv")
        require(tsv.isFile) { "zip 안에 clips.tsv가 없어요" }
        require(parse(tsv.readText()).isNotEmpty()) { "clips.tsv가 비어 있어요" }
        val d = File(dir(ctx), name)
        d.deleteRecursively()
        check(tmp.renameTo(d)) { "저장 실패" }
        cached = null
        return name
    }

    fun delete(ctx: Context, name: String) {
        File(dir(ctx), name).deleteRecursively()
        cached = null
    }
}
