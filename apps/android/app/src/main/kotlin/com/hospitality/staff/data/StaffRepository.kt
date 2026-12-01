package com.hospitality.staff.data

import com.hospitality.staff.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.query.Order
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

object Backend {
    private lateinit var sessionStore: io.github.jan.supabase.auth.SessionManager
    fun initialize(value: android.content.Context) { if(!::sessionStore.isInitialized) sessionStore = SecureSessionManager(value.applicationContext) }
    val configured get() = BuildConfig.SUPABASE_ANON_KEY.isNotBlank()
    val client: SupabaseClient by lazy {
        createSupabaseClient(BuildConfig.SUPABASE_URL, BuildConfig.SUPABASE_ANON_KEY) {
            install(Auth) { sessionManager = sessionStore }
            install(Postgrest)
        }
    }
}
open class StaffRepository(private val overrideDb: SupabaseClient? = null) {
    private val db: SupabaseClient get() = overrideDb ?: Backend.client
    open suspend fun call(name: String, args: JsonObject = EmptyJson): JsonElement = db.postgrest.rpc(name, args).data.let { if(it.isBlank()) JsonNull else Json.parseToJsonElement(it) }
    suspend fun objectCall(name: String, args: JsonObject = EmptyJson): JsonObject = call(name, args) as? JsonObject ?: EmptyJson
    suspend fun workspace(property: String? = null) = Workspace.parse(objectCall("mobile_workspace", json("p_property" to property)))
    open suspend fun bookingSetup(property: String): JsonObject = coroutineScope {
        val types = async { Json.parseToJsonElement(db.from("accommodation_types").select(Columns.list("id", "name", "max_occupancy", "base_rate")) { filter { eq("property_id", property) }; order("name", Order.ASCENDING) }.data) }
        val rates = async { Json.parseToJsonElement(db.from("rate_plans").select(Columns.list("id", "name", "adjustment_percent")) { filter { eq("property_id", property) }; order("name", Order.ASCENDING) }.data) }
        val defaults = async { call("property_booking_defaults", json("p_property" to property)) }
        val guests = async { call("frontdesk_guest_choices", json("p_property" to property)) }
        val welcome = async { call("booking_welcome_status", json("p_property" to property)) }
        json("types" to types.await(), "rates" to rates.await(), "defaults" to defaults.await(), "guests" to guests.await(), "welcome" to welcome.await())
    }
    suspend fun documentPhoto(document: String): ByteArray = withContext(Dispatchers.IO) {
        // Storage stays private. The existing staff endpoint audits access as the caller,
        // then signs the checked preview server-side; Android never gets service credentials.
        val token = db.auth.currentSessionOrNull()?.accessToken ?: error("Sign in before reviewing documents.")
        val access = URL("${BuildConfig.SUPABASE_URL.trimEnd('/')}/functions/v1/document-access").openConnection() as HttpURLConnection
        val signed = try {
            access.connectTimeout = 15_000; access.readTimeout = 15_000; access.instanceFollowRedirects = false
            access.requestMethod = "POST"; access.doOutput = true
            access.setRequestProperty("Authorization", "Bearer $token")
            access.setRequestProperty("apikey", BuildConfig.SUPABASE_ANON_KEY)
            access.setRequestProperty("Content-Type", "application/json")
            access.outputStream.use { it.write(json("document_id" to document, "reason" to "Verify guest identity and booking documents in Hospitality Android").toString().toByteArray()) }
            check(access.responseCode == 200) { "Only checked identity photos can be opened. Refresh or review the document in the web workspace." }
            access.inputStream.bufferedReader().use { URI(Json.parseToJsonElement(it.readText()).jsonObject.text("url")) }
        } finally { access.disconnect() }
        check(signed.rawPath.startsWith("/storage/v1/object/sign/guest-documents/") && signed.rawUserInfo == null && signed.rawQuery != null) { "Private photo link unavailable." }
        // Local Edge Functions sign using an internal Docker hostname. Keep the checked
        // bucket/path/query, but always fetch from the app's configured Supabase origin.
        val url = "${BuildConfig.SUPABASE_URL.trimEnd('/')}${signed.rawPath}?${signed.rawQuery}"
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000; connection.readTimeout = 15_000; connection.instanceFollowRedirects = false
            check(connection.responseCode == 200) { "Photo unavailable" }
            connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream(); val buffer = ByteArray(8192)
                while(true) { val count = input.read(buffer); if(count < 0) break; check(output.size() + count <= 10 * 1024 * 1024) { "Photo too large" }; output.write(buffer, 0, count) }
                output.toByteArray()
            }
        } finally { connection.disconnect() }
    }
}
