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
import wallet.core.jni.CoinType
import wallet.core.jni.HDWallet
import wallet.core.jni.AnySigner
import wallet.core.jni.Bitcoin
import wallet.core.jni.Ethereum
import wallet.core.jni.Solana
import wallet.core.jni.Tron
import wallet.core.jni.PrivateKey
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class MainActivity : Activity() {
    private lateinit var wv: WebView

    companion object {
        const val KEY_ALIAS = "sv_wallet_aes_key"
        const val PREFS = "sv_wallet_prefs"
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
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        kg.init(spec)
        return kg.generateKey()
    }

    private fun encryptSeed(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun decryptSeed(enc: String): String {
        val parts = enc.split(":")
        if (parts.size != 2) return ""
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ct = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), StandardCharsets.UTF_8)
    }

    private fun coinFor(chain: String): CoinType = when (chain.uppercase()) {
        "BTC" -> CoinType.BITCOIN
        "LTC" -> CoinType.LITECOIN
        "SOL" -> CoinType.SOLANA
        "ETH" -> CoinType.ETHEREUM
        "BNB" -> CoinType.SMARTCHAIN
        "MATIC", "POL" -> CoinType.POLYGON
        "ARB" -> CoinType.ARBITRUM
        "OP" -> CoinType.OPTIMISM
        "AVAX" -> CoinType.AVALANCHE
        "FTM" -> CoinType.FANTOM
        "CELO" -> CoinType.CELO
        "TRX", "USDT" -> CoinType.TRON
        "TON" -> CoinType.TON
        "APT" -> CoinType.APTOS
        "NEAR" -> CoinType.NEAR
        "STRK" -> CoinType.STARKNET
        "KAVA" -> CoinType.KAVA
        "MNT" -> CoinType.MANTLE
        "DOGE" -> CoinType.DOGECOIN
        "BCH" -> CoinType.BITCOINCASH
        "ZEC" -> CoinType.ZCASH
        "DAI", "USDC", "LINK", "UNI", "AAVE", "PEPE", "SHIB", "WBTC", "WETH" -> CoinType.ETHEREUM
        else -> CoinType.ETHEREUM
    }

    inner class Bridge {
        private val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        @JavascriptInterface fun copyText(text: String) {
            (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("wallet", text))
        }

        @JavascriptInterface fun generateSeed(): String {
            val words = HDWallet(128, "").mnemonic
            prefs.edit().putString("seed_enc", encryptSeed(words)).apply()
            return words
        }

        @JavascriptInterface fun getSeed(): String {
            val enc = prefs.getString("seed_enc", "") ?: ""
            return if (enc.isEmpty()) "" else try { decryptSeed(enc) } catch (e: Exception) { "" }
        }

        @JavascriptInterface fun hasSeed(): Boolean =
            (prefs.getString("seed_enc", "") ?: "").isNotEmpty()

        @JavascriptInterface fun deriveAddress(chain: String, index: Int): String {
            val seed = getSeed()
            if (seed.isEmpty()) return ""
            return try {
                HDWallet(seed, "").getAddressForCoin(coinFor(chain))
            } catch (e: Exception) { "ERR: ${e.message}" }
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
                val stream = if (code >= 400) conn.errorStream else conn.inputStream
                val br = BufferedReader(InputStreamReader(stream, StandardCharsets.UTF_8))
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
            return try {
                val seed = getSeed()
                if (seed.isEmpty()) return JSONObject().put("ok", false).put("err", "no seed").toString()
                val wallet = HDWallet(seed, "")
                val pk: PrivateKey = wallet.getKeyForCoin(coinFor(chain))
                val signingInput = Ethereum.SigningInput.newBuilder()
                    .setChainId(chainId)
                    .setNonce(nonce.toLong())
                    .setGasPrice(gasPrice)
                    .setGasLimit("21000")
                    .setToAddress(to)
                    .setTransaction(Ethereum.Transaction.newBuilder()
                        .setTransfer(Ethereum.Transaction.Transfer.newBuilder()
                            .setAmount(amountWei)
                            .build())
                        .build())
                    .setPrivateKey(pk.data())
                    .build()
                val output = AnySigner.sign(signingInput.toByteArray(), CoinType.ETHEREUM, Ethereum.SigningOutput.parser())
                JSONObject().put("ok", true).put("encoded", output.encoded).toString()
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("err", e.message).toString()
            }
        }

        @JavascriptInterface fun signBtcTx(chain: String, to: String, amountSats: Long, feeSats: Long): String {
            return try {
                val seed = getSeed()
                if (seed.isEmpty()) return JSONObject().put("ok", false).put("err", "no seed").toString()
                val coin = if (chain.equals("LTC", true)) CoinType.LITECOIN else CoinType.BITCOIN
                val wallet = HDWallet(seed, "")
                val pk = wallet.getKeyForCoin(coin)
                val signingInput = Bitcoin.SigningInput.newBuilder()
                    .setHashType(Bitcoin.ScriptHashType.P2WPKH)
                    .setAmount(amountSats)
                    .setByteFee(feeSats)
                    .setToAddress(to)
                    .setChangeAddress(wallet.getAddressForCoin(coin))
                    .addPrivateKey(pk.data().toByteArray())
                    .build()
                val output = AnySigner.sign(signingInput.toByteArray(), coin, Bitcoin.SigningOutput.parser())
                JSONObject().put("ok", true).put("encoded", output.encoded).toString()
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("err", e.message).toString()
            }
        }

        @JavascriptInterface fun signSolTx(chain: String, to: String, amountLamports: Long, recentBlockhash: String): String {
            return try {
                val seed = getSeed()
                if (seed.isEmpty()) return JSONObject().put("ok", false).put("err", "no seed").toString()
                val wallet = HDWallet(seed, "")
                val pk = wallet.getKeyForCoin(CoinType.SOLANA)
                val signingInput = Solana.SigningInput.newBuilder()
                    .setRecentBlockhash(recentBlockhash)
                    .setPrivateKey(pk.data())
                    .setTransferTransaction(Solana.Transfer.newBuilder()
                        .setToPubkey(to)
                        .setLamports(amountLamports)
                        .build())
                    .build()
                val output = AnySigner.sign(signingInput.toByteArray(), CoinType.SOLANA, Solana.SigningOutput.parser())
                JSONObject().put("ok", true).put("encoded", output.encoded).toString()
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("err", e.message).toString()
            }
        }

        @JavascriptInterface
        fun signErc20Tx(
            chain: String,
            contract: String,
            to: String,
            amountRaw: String,
            decimals: Int,
            nonce: Int,
            gasPrice: String,
            chainId: Int
        ): String {
            return try {
                val seed = getSeed()
                if (seed.isEmpty()) return JSONObject().put("ok", false).put("err", "no seed").toString()
                val wallet = HDWallet(seed, "")
                val pk: PrivateKey = wallet.getKeyForCoin(coinFor(chain))
                val cleanTo = to.removePrefix("0x").padStart(64, '0')
                val amountHex = java.math.BigInteger(amountRaw).toString(16).padStart(64, '0')
                val data = "0xa9059cbb" + cleanTo + amountHex
                val signingInput = Ethereum.SigningInput.newBuilder()
                    .setChainId(chainId)
                    .setNonce(nonce.toLong())
                    .setGasPrice(gasPrice)
                    .setGasLimit("65000")
                    .setToAddress(contract)
                    .setTransaction(Ethereum.Transaction.newBuilder()
                        .setContractGeneric(Ethereum.Transaction.ContractGeneric.newBuilder()
                            .setAmount(amountRaw)
                            .setData(byteArrayToHex(data).let { hexStringToByteArray(it) })
                            .build())
                        .build())
                    .setPrivateKey(pk.data())
                    .build()
                val output = AnySigner.sign(signingInput.toByteArray(), CoinType.ETHEREUM, Ethereum.SigningOutput.parser())
                JSONObject().put("ok", true).put("encoded", output.encoded).toString()
            } catch (e: Exception) {
                JSONObject().put("ok", false).put("err", e.message).toString()
            }
        }

        private fun byteArrayToHex(s: String): String = s
        private fun hexStringToByteArray(s: String): ByteArray {
            val clean = s.removePrefix("0x")
            val out = ByteArray(clean.length / 2)
            for (i in out.indices) {
                out[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
            }
            return out
        }

    }
}
