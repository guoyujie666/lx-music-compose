import java.io.File
import java.util.Base64
import java.util.Properties

plugins {
    id("com.android.application") version "9.3.0" apply false
    id("com.android.library") version "9.3.0" apply false
    kotlin("android") version "2.4.10" apply false
    kotlin("plugin.compose") version "2.4.10" apply false
    kotlin("plugin.serialization") version "2.4.10" apply false
    id("com.google.devtools.ksp") version "2.3.10" apply false
    id("com.google.dagger.hilt.android") version "2.60.1" apply false
    id("io.github.takahirom.roborazzi") version "1.81.0" apply false
}

tasks.register("clean", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}

// ─────────────────────────────────────────────────────────────────────────────
// 自适应 release 签名材料解析（:app 与 :wear 共用，只在这里解析一次）
//
// 环境变量优先带 ANDROID_ 前缀（与仓库 secrets 命名一致），同时兼容无前缀写法；
// 全部可用 local.properties 兜底。
//
// keystore 文件（取第一个命中）：
//   1. ANDROID_KEYSTORE_FILE   → KEYSTORE_FILE   → local.properties: keystore.file
//   2. ANDROID_KEYSTORE_BASE64 → KEYSTORE_BASE64 → local.properties: keystore.base64
//      （自动解码到 <root>/build/signing/release.keystore，内容一致时不重写）
//   3. 仓库根目录的 lxmusic.keystore
//
// 密码：ANDROID_KEYSTORE_PASSWORD / KEYSTORE_PASSWORD / keystore.password
// 别名：ANDROID_KEY_ALIAS        / KEY_ALIAS           / keystore.alias
// 密钥密码：ANDROID_KEY_PASSWORD / KEY_PASSWORD        / keystore.keyPassword
//        （缺省回落到 store 密码，兼容 PKCS12）
//
// 材料不完整时不会静默降级成 debug 签名，release 会产出 unsigned APK，
// 由 CI 的 apksigner 校验环节明确失败。
// ─────────────────────────────────────────────────────────────────────────────
val localSigningProps = Properties().apply {
    val f = file("local.properties")
    if (f.isFile) f.inputStream().use { load(it) }
}

fun signingEnv(vararg names: String): String? {
    for (name in names) {
        val value = System.getenv(name)?.trim()
        if (!value.isNullOrEmpty()) return value
    }
    return null
}

fun signingRaw(propName: String, vararg envNames: String): String? =
    signingEnv(*envNames) ?: localSigningProps.getProperty(propName)?.trim()?.takeIf { it.isNotEmpty() }

val signingStoreFile: File? = run {
    val fromPath = signingRaw("keystore.file", "ANDROID_KEYSTORE_FILE", "KEYSTORE_FILE")
        ?.let { file(it) }
        ?.takeIf { it.isFile }
    if (fromPath != null) return@run fromPath

    val fromBase64 = signingRaw("keystore.base64", "ANDROID_KEYSTORE_BASE64", "KEYSTORE_BASE64")
        ?.let { encoded ->
            val target = layout.buildDirectory.file("signing/release.keystore").get().asFile
            val bytes = Base64.getMimeDecoder().decode(encoded)
            if (!target.isFile || !target.readBytes().contentEquals(bytes)) {
                target.parentFile.mkdirs()
                target.writeBytes(bytes)
            }
            target
        }
    if (fromBase64 != null) return@run fromBase64

    file("lxmusic.keystore").takeIf { it.isFile }
}

val signingStorePassword: String =
    signingRaw("keystore.password", "ANDROID_KEYSTORE_PASSWORD", "KEYSTORE_PASSWORD").orEmpty()
val signingKeyAlias: String =
    signingRaw("keystore.alias", "ANDROID_KEY_ALIAS", "KEY_ALIAS").orEmpty()
val signingKeyPassword: String =
    signingRaw("keystore.keyPassword", "ANDROID_KEY_PASSWORD", "KEY_PASSWORD") ?: signingStorePassword
val signingReady: Boolean =
    signingStoreFile != null && signingStorePassword.isNotEmpty() && signingKeyAlias.isNotEmpty()

extra["releaseSigning"] = mapOf(
    "storeFile" to signingStoreFile,
    "storePassword" to signingStorePassword,
    "keyAlias" to signingKeyAlias,
    "keyPassword" to signingKeyPassword,
    "ready" to signingReady,
)

if (signingReady) {
    logger.lifecycle(
        "[signing] release 签名已启用：keystore=${signingStoreFile!!.absolutePath} alias=$signingKeyAlias"
    )
} else {
    logger.lifecycle(
        "[signing] release 签名材料不完整，release 将产出 unsigned APK。" +
            " keystore=${signingStoreFile ?: "<未找到>"}" +
            " password=${if (signingStorePassword.isEmpty()) "<缺失>" else "<已提供>"}" +
            " alias=${signingKeyAlias.ifEmpty { "<缺失>" }}"
    )
}
