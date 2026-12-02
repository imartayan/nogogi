package com.nogogi.app.barcode

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class BarcodeProduct(
    val barcode: String,
    val productName: String,
    val brand: String?,
    val ingredientsText: String?,
    val source: String
)

sealed interface BarcodeLookupResult {
    data class Found(val product: BarcodeProduct) : BarcodeLookupResult
    data class NotFound(val barcode: String, val message: String) : BarcodeLookupResult
    data class Error(val barcode: String, val message: String) : BarcodeLookupResult
}

/**
 * Experimental online barcode lookup:
 * 1) Food Safety Korea (MFDS) I2570 (barcode -> report number) + C002 (report number -> raw ingredients).
 * 2) Open Food Facts fallback (zero API key needed).
 */
object BarcodeLookupClient {

    suspend fun lookup(barcode: String, mfdsApiKey: String?): BarcodeLookupResult =
        withContext(Dispatchers.IO) {
            val cleanCode = barcode.trim()
            if (cleanCode.isEmpty()) {
                return@withContext BarcodeLookupResult.Error(barcode, "Empty barcode")
            }

            var mfdsPartial: BarcodeProduct? = null
            val key = mfdsApiKey?.trim().orEmpty()
            if (key.isNotEmpty()) {
                val mfdsResult = runCatching { queryFoodSafetyKorea(cleanCode, key) }.getOrNull()
                if (mfdsResult != null) {
                    if (!mfdsResult.ingredientsText.isNullOrBlank()) {
                        return@withContext BarcodeLookupResult.Found(mfdsResult)
                    }
                    mfdsPartial = mfdsResult
                }
            }

            val offResult = runCatching { queryOpenFoodFacts(cleanCode) }.getOrNull()
            if (offResult != null && !offResult.ingredientsText.isNullOrBlank()) {
                return@withContext BarcodeLookupResult.Found(offResult)
            }

            if (mfdsPartial != null) {
                return@withContext BarcodeLookupResult.Found(mfdsPartial)
            }
            if (offResult != null) {
                return@withContext BarcodeLookupResult.Found(offResult)
            }

            val hint = if (key.isEmpty()) {
                "Not found in Open Food Facts. Add a free Food Safety Korea API key in Settings for Korean MFDS lookups, or scan the label with OCR."
            } else {
                "Product not found in Food Safety Korea or Open Food Facts. Try scanning the ingredient label directly with OCR."
            }
            BarcodeLookupResult.NotFound(cleanCode, hint)
        }

    private fun queryFoodSafetyKorea(barcode: String, apiKey: String): BarcodeProduct? {
        val encKey = URLEncoder.encode(apiKey, "UTF-8")
        val encCode = URLEncoder.encode(barcode, "UTF-8")

        // Step 1: I2570 maps retail barcode -> product name + manufacturing report number
        val i2570Url = "http://openapi.foodsafetykorea.go.kr/api/$encKey/I2570/json/1/5/BRCD_NO=$encCode"
        val i2570Body = httpGet(i2570Url) ?: return null
        val i2570Obj = JSONObject(i2570Body).optJSONObject("I2570") ?: return null
        val rows = i2570Obj.optJSONArray("row") ?: return null
        if (rows.length() == 0) return null

        val first = rows.getJSONObject(0)
        val productName = first.optString("PRDT_NM").trim().ifEmpty { barcode }
        val brand = first.optString("CMPNY_NM").trim().ifEmpty { null }
        val reportNo = first.optString("PRDLST_REPORT_NO").trim()

        var rawIngredients: String? = null
        if (reportNo.isNotEmpty()) {
            // Step 2: C002 maps report number -> official Korean raw materials (RAWMTRL_NM)
            val encReport = URLEncoder.encode(reportNo, "UTF-8")
            val c002Url = "http://openapi.foodsafetykorea.go.kr/api/$encKey/C002/json/1/5/PRDLST_REPORT_NO=$encReport"
            val c002Body = runCatching { httpGet(c002Url) }.getOrNull()
            if (c002Body != null) {
                val c002Rows = JSONObject(c002Body)
                    .optJSONObject("C002")
                    ?.optJSONArray("row")
                if (c002Rows != null && c002Rows.length() > 0) {
                    rawIngredients = c002Rows.getJSONObject(0)
                        .optString("RAWMTRL_NM")
                        .trim()
                        .ifEmpty { null }
                }
            }
        }

        return BarcodeProduct(
            barcode = barcode,
            productName = productName,
            brand = brand,
            ingredientsText = rawIngredients,
            source = "Food Safety Korea (MFDS)"
        )
    }

    private fun queryOpenFoodFacts(barcode: String): BarcodeProduct? {
        val encCode = URLEncoder.encode(barcode, "UTF-8")
        val url = "https://world.openfoodfacts.org/api/v2/product/$encCode.json" +
            "?fields=product_name,product_name_ko,product_name_ja,brands,ingredients_text,ingredients_text_en,ingredients_text_ko,ingredients_text_ja"
        val body = httpGet(url) ?: return null
        val root = JSONObject(body)
        if (root.optInt("status", 0) != 1) return null
        val p = root.optJSONObject("product") ?: return null

        val name = p.optString("product_name").trim()
            .ifEmpty { p.optString("product_name_ko").trim() }
            .ifEmpty { p.optString("product_name_ja").trim() }
            .ifEmpty { barcode }
        val brand = p.optString("brands").trim().ifEmpty { null }
        val ingredients = p.optString("ingredients_text_en").trim()
            .ifEmpty { p.optString("ingredients_text_ko").trim() }
            .ifEmpty { p.optString("ingredients_text_ja").trim() }
            .ifEmpty { p.optString("ingredients_text").trim() }
            .ifEmpty { null }

        return BarcodeProduct(
            barcode = barcode,
            productName = name,
            brand = brand,
            ingredientsText = ingredients,
            source = "Open Food Facts"
        )
    }

    private fun httpGet(urlString: String): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6000
            readTimeout = 8000
            setRequestProperty("User-Agent", "NoGogi-Android (https://github.com/imartayan/nogogi)")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }
}
