package com.he.trialclaimer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class MainActivity : Activity() {
    private lateinit var wv: WebView

    companion object {
        const val KEY_ALIAS = "sv_wallet_aes_key"
        const val PREFS = "sv_wallet_prefs"
        val BIP39_WORDS = arrayOf(
            "abandon","ability","able","about","above","absent","absorb","abstract","absurd","abuse","access","accident",
            "account","accuse","achieve","acid","acoustic","acquire","across","act","action","actor","actress","actual",
            "adapt","add","addict","address","adjust","admit","adult","advance","advice","aerobic","affair","afford",
            "afraid","again","age","agent","agree","ahead","aim","air","airport","aisle","alarm","album","alcohol","alert"
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wv = WebView(this)
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.allowFileAccess = true
        s.databaseEnabled = true
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        s.userAgentString = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

        wv.addJavascriptInterface(Bridge(), "AndroidBridge")
        wv.webViewClient = WebViewClient()
        wv.webChromeClient = WebChromeClient()
        wv.loadUrl("file:///android_asset/index.html")
        setContentView(wv)
    }

    override fun onBackPressed() {
        if (wv.canGoBack()) wv.goBack() else super.onBackPressed()
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(KEY_ALIAS)) {
            return (ks.getEntry(KEY_ALIAS, null) as KeyStore.SecretKeyEntry).secretKey
        }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        return kg.generateKey()
    }

    private fun encryptSeed(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        return Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(c.doFinal(plain.toByteArray(StandardCharsets.UTF_8)), Base64.NO_WRAP)
    }

    private fun decryptSeed(enc: String): String {
        val p = enc.split(":")
        if (p.size != 2) return ""
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, Base64.decode(p[0], Base64.NO_WRAP)))
        return String(c.doFinal(Base64.decode(p[1], Base64.NO_WRAP)), StandardCharsets.UTF_8)
    }

    inner class Bridge {
        private val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        @JavascriptInterface fun copyText(text: String) {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("wallet", text))
        }

        @JavascriptInterface fun generateSeed(): String {
            val r = SecureRandom()
            val words = (1..12).map { BIP39_WORDS[r.nextInt(BIP39_WORDS.size)] }.joinToString(" ")
            prefs.edit().putString("seed_enc", encryptSeed(words)).apply()
            return words
        }

        @JavascriptInterface fun getSeed(): String {
            val enc = prefs.getString("seed_enc", "") ?: ""
            return if (enc.isEmpty()) "" else try { decryptSeed(enc) } catch (e: Exception) { "" }
        }

        @JavascriptInterface fun deriveAddress(chain: String, index: Int): String {
            val seed = getSeed()
            if (seed.isEmpty()) return ""
            // placeholder deterministic address until libs bundled
            val md = MessageDigest.getInstance("SHA-256")
            val h = md.digest((seed + "|" + chain + "|" + index).toByteArray()).joinToString("") { "%02x".format(it) }
            return when (chain.uppercase()) {
                "BTC" -> "bc1q" + h.take(38)
                "LTC" -> "ltc1q" + h.take(38)
                "SOL" -> "4Nd1m" + h.take(36).uppercase()
                "TRX" -> "T" + h.take(33).uppercase()
                else -> "0x" + h.take(40)
            }
        }

        @JavascriptInterface fun httpRequest(method: String, urlStr: String, headersJson: String, body: String): String {
            return try {
                val conn = URL(urlStr).openConnection() as HttpURLConnection
                conn.requestMethod = method
                conn.connectTimeout = 20000
                conn.readTimeout = 20000
                if (headersJson.isNotEmpty()) {
                    val h = JSONObject(headersJson)
                    val keys = h.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        conn.setRequestProperty(k, h.getString(k))
                    }
                }
                if (body.isNotEmpty() && method != "GET") {
                    conn.doOutput = true
                    if (conn.getRequestProperty("Content-Type") == null)
                        conn.setRequestProperty("Content-Type", "application/json")
                    conn.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
                }
                val code = conn.responseCode
                val br = BufferedReader(InputStreamReader(
                    if (code >= 400) conn.errorStream else conn.inputStream, StandardCharsets.UTF_8))
                val sb = StringBuilder()
                var line: String?
                while (br.readLine().also { line = it } != null) sb.append(line)
                br.close()
                JSONObject().put("status", code).put("body", sb.toString()).toString()
            } catch (e: Exception) {
                JSONObject().put("status", 0).put("body", "ERR: ${e.message}").toString()
            }
        }

        @JavascriptInterface fun signEvmTx(chain: String, to: String, amountWei: String, nonce: Int, gasPrice: String, chainId: Int): String {
            return JSONObject().put("ok", false).put("err", "signing library not bundled yet").toString()
        }
        @JavascriptInterface fun signErc20Tx(chain: String, contract: String, to: String, amountRaw: String, decimals: Int, nonce: Int, gasPrice: String, chainId: Int): String {
            return JSONObject().put("ok", false).put("err", "token signing library not bundled yet").toString()
        }
        @JavascriptInterface fun signBtcTx(chain: String, to: String, amountSats: Long, feeSats: Long): String {
            return JSONObject().put("ok", false).put("err", "BTC signing library not bundled yet").toString()
        }
    }
}
