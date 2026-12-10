package com.mireli.driver
import android.app.Application
import android.net.Uri
import android.util.Base64
import android.util.Patterns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mireli.driver.data.*
import com.mireli.driver.domain.GeoPoint
import com.mireli.driver.domain.DriverDestination
import com.mireli.driver.domain.DriverRoute
import com.mireli.driver.domain.SgrTimetable
import com.mireli.driver.domain.WalletLine
import com.mireli.driver.domain.WalletPage
import com.mireli.driver.domain.WalletSnapshot
import com.mireli.driver.domain.WalletStatement
import com.mireli.driver.domain.WalletSummary
import com.mireli.driver.domain.WithdrawalStatus
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

private const val DEFAULT_SUPPORT_EMAIL = "mirelisgr001@gmail.com"

data class DocumentUpload(val type: String, val uploading: Boolean = false, val uploaded: Boolean = false, val message: String? = null)

data class DriverServiceState(val loading:Boolean=true,val signedIn:Boolean=false,val challengeId:String?=null,
    val demoCode:String?=null,val challengeEmail:String?=null,val onboarding:JSONObject?=null,val earnings:JSONObject?=null,val support:JSONObject?=null,val supportSent:Int=0,val eligibility:JSONObject?=null,val trips:JSONObject?=null,val tripDataCurrent:Boolean=false,val pendingTripAction:Boolean=false,val emailSignInOpen:Boolean?=null,val registrationOpen:Boolean?=null,val navigationOpen:Boolean=false,val serviceMessage:String?=null,val supportEmail:String=DEFAULT_SUPPORT_EMAIL,val resendAt:Long=0,val error:String?=null,
    val airportTransfers: JSONObject? = null,
    val airportTransfersSyncedAt: Instant? = null,
    val documentUpload: DocumentUpload? = null, val destinationSearchOpen: Boolean = false, val satelliteOpen: Boolean = false,
    val destinationNavigationOpen: Boolean = false,
    val trackingOpen: Boolean = false, val supportPhone: String? = null, val supportDraft: SupportDraft = SupportDraft(),
    val supportError: String? = null,
    // Driver wallet. Every amount comes from the server ledger; the app never
    // derives a balance of its own.
    val wallet: WalletSnapshot? = null, val walletSummary: WalletSummary? = null,
    val walletLines: List<WalletLine> = emptyList(), val walletNextCursor: String? = null,
    val walletSyncedAt: Long? = null, val walletStale: Boolean = false,
    val walletLoading: Boolean = false, val walletError: String? = null,
    val walletFilterType: String? = null, val walletFilterDays: Int? = null,
    val withdrawalStatus: WithdrawalStatus? = null, val withdrawalSubmitting: Boolean = false,
    val walletStatement: WalletStatement? = null, val walletStatementLoading: Boolean = false)
internal data class TrainSchedule(
    val services: List<SgrTimetable.Service>? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
)

internal data class DriverPhoto(
    val jpeg: ByteArray? = null,
    val loading: Boolean = false,
    val message: String? = null,
    val failed: Boolean = false,
)

class DriverServicesViewModel(application:Application):AndroidViewModel(application) {
    private val api=DriverApi()
    private val sessions=DriverSessionStore(application)
    private var session:DriverSession?=null
    private var driverId:String?=null
    private var driverEntryIntent = false
    private var workGeneration = 0L
    private val tripCacheLock = Mutex()
    private val supportDraftLock = Mutex()
    private val mutable=MutableStateFlow(DriverServiceState())
    private val starting = MutableStateFlow(true)
    val startupLoading = starting.asStateFlow()
    val state=mutable.asStateFlow()
    private val timetable = MutableStateFlow(TrainSchedule())
    internal val trainSchedule = timetable.asStateFlow()
    private val photo = MutableStateFlow(DriverPhoto())
    internal val profilePhoto = photo.asStateFlow()
    private var timetableJob: Job? = null

    fun refreshTimetable() {
        if (timetableJob?.isActive == true) return
        timetableJob = viewModelScope.launch {
            timetable.value = timetable.value.copy(loading = true, failed = false)
            try {
                timetable.value = TrainSchedule(api.timetable())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                timetable.value = timetable.value.copy(loading = false, failed = true)
            }
        }
    }

    fun loadProfilePhoto() = changePhoto()

    fun uploadProfilePhoto(uri: Uri) = changePhoto("PUT", uri)

    fun removeProfilePhoto() = changePhoto("DELETE")

    private fun changePhoto(method: String = "GET", uri: Uri? = null) {
        val activeSession = session ?: return
        if (photo.value.loading || (method != "GET" && mutable.value.loading)) return
        photo.value = photo.value.copy(loading = true, message = null)
        viewModelScope.launch {
            try {
                val bytes = uri?.let { prepareDriverProfilePhoto(getApplication(), it) }
                if (session !== activeSession) return@launch
                val response = api.request("/profile-photo", method, activeSession.token, bytes = bytes,
                    headers = if (bytes != null) mapOf("Content-Type" to "image/jpeg") else emptyMap())
                val jpeg = (response.get("photo") as? String)?.let { Base64.decode(it, Base64.DEFAULT) }
                if (session === activeSession) photo.value = DriverPhoto(jpeg, message = when (method) {
                    "PUT" -> "Photo saved"
                    "DELETE" -> "Photo removed"
                    else -> null
                })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (session === activeSession) {
                    val message = if (error is InvalidDriverPhoto) error.message else when (method) {
                        "PUT" -> "Photo could not be saved. Try again."
                        "DELETE" -> "Photo could not be removed. Try again."
                        else -> "Photo could not be loaded. Refresh to try again."
                    }
                    photo.value = photo.value.copy(loading = false, message = message, failed = true)
                }
            }
        }
    }

    init {viewModelScope.launch {
        val restoredSession = withContext(Dispatchers.IO) { sessions.restore() }
        session = restoredSession.session
        val cached = session?.let { activeSession ->
            withContext(Dispatchers.IO) {
                sessions.savedTrip(activeSession)?.let { snapshot ->
                    val id = snapshot.optString("driverId").takeIf { it.isNotBlank() } ?: return@let null
                    if (snapshot.optJSONObject("trip") == null) return@let null
                    val pending = runCatching { sessions.savedAction(id) != null }.getOrDefault(false)
                    snapshot to pending
                }
            }
        }
        val cachedTrip = cached?.first
        val supportDraft = session?.let { withContext(Dispatchers.IO) { sessions.savedSupportDraft(it) } } ?: SupportDraft()
        driverId = cachedTrip?.optString("driverId")
        mutable.value = DriverServiceState(
            signedIn = session != null,
            trips = cachedTrip?.let { JSONObject().put("trips", JSONArray().put(it.getJSONObject("trip"))).put("cached", true) },
            pendingTripAction = cached?.second == true,
            supportDraft = supportDraft,
            error = restoredSession.message,
        )
        runWork {
            try {
                serviceStatus()
                if (session != null) loadAccount()
            } finally {
                starting.value = false
            }
        }
    }}
    private fun work(operation:suspend()->Unit) {
        if(mutable.value.loading)return
        workGeneration++
        mutable.value=mutable.value.copy(loading=true,error=null)
        viewModelScope.launch { runWork(operation) }
    }
    private suspend fun runWork(operation: suspend () -> Unit) {
        try {
            operation()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (error is DriverServiceException && error.sessionRejected) {
                clearSession("Your session expired. Sign in again.")
            } else {
                val message = if (error is DriverServiceException) error.message
                    else "The action could not be confirmed. Check your connection and refresh before retrying."
                mutable.value = mutable.value.copy(error = message)
            }
        } finally {
            mutable.value = mutable.value.copy(loading = false)
        }
    }
    private suspend fun serviceStatus() {
        val status = try {
            api.serviceStatus().also {
                if (it.optString("apiVersion") != "v1" || it.opt("simulation") != BuildConfig.DRIVER_SERVICE_TEST) {
                    throw DriverServiceException(503, "This build cannot connect to that service environment.")
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            mutable.value = mutable.value.copy(emailSignInOpen = null, registrationOpen = null,
                navigationOpen = false, destinationSearchOpen = false, destinationNavigationOpen = false,
                satelliteOpen = false, trackingOpen = false, serviceMessage = null)
            throw error
        }
        driverEntryIntent = status.optBoolean("driverEntryIntent")
        val contactEmail = status.optString("supportEmail").takeIf { Patterns.EMAIL_ADDRESS.matcher(it).matches() }
        mutable.value = mutable.value.copy(
            emailSignInOpen = status.opt("emailSignInOpen") == true,
            registrationOpen = status.opt("registrationOpen") == true,
            navigationOpen = status.opt("navigationOpen") == true,
            destinationSearchOpen = status.opt("destinationSearchOpen") == true,
            destinationNavigationOpen = status.optBoolean("destinationNavigationOpen", status.optBoolean("destinationSearchOpen")),
            satelliteOpen = status.opt("satelliteOpen") == true,
            serviceMessage = status.optString("message").takeIf { it.isNotBlank() && it != "null" },
            supportEmail = contactEmail ?: DEFAULT_SUPPORT_EMAIL,
            supportPhone = status.optString("supportPhone").takeIf { it.matches(Regex("^\\+?[0-9]{7,15}$")) },
            trackingOpen = com.mireli.driver.service.TripBroadcastService.supported(status)
        )
    }

    fun refreshAirportTransfers() = work {
        val active = session ?: return@work
        val data = api.request("/airport-transfers", token = active.token)
        if (session === active) applyAirportTransfers(data)
    }

    fun setRideService(service: String) = work {
        val active = session ?: return@work
        val data = api.request("/ride-service", "PUT", active.token, json = JSONObject().put("rideService", service))
        if (session === active) applyAirportTransfers(data)
    }

    fun airportTransferCommand(id: String, action: String) = work {
        val active = session ?: return@work
        val data = api.request("/airport-transfers/$id/commands", "POST", active.token, json = JSONObject().put("action", action))
        if (session === active) applyAirportTransfers(data)
    }

    private fun applyAirportTransfers(data: JSONObject) {
        mutable.value = mutable.value.copy(airportTransfers = data, airportTransfersSyncedAt = Instant.now())
    }
    suspend fun shareAirportPosition(id: String, leg: String, location: android.location.Location, etaSeconds: Int?) {
        val active = session ?: return
        val payload = JSONObject()
            .put("leg", leg)
            .put("lat", location.latitude)
            .put("lng", location.longitude)
            .put("recordedAt", java.time.Instant.ofEpochMilli(location.time).toString())
            .put("etaSeconds", etaSeconds ?: JSONObject.NULL)
        api.request("/airport-transfers/$id/position", "POST", active.token, json = payload)
    }

    fun refreshServiceStatus()=work {serviceStatus()}
    fun requestCode(email:String, registering:Boolean=false)=work {
        if(mutable.value.resendAt>System.currentTimeMillis())throw DriverServiceException(429,"Please wait before requesting another code.")
        serviceStatus()
        if(mutable.value.emailSignInOpen!=true)throw DriverServiceException(503,"Driver email sign-in is not available yet. Please check again later.")
        if(registering && mutable.value.registrationOpen != true)throw DriverServiceException(503,"New driver applications are paused.")
        if (!driverEntryIntent) throw DriverServiceException(503, "Sign-in update is still rolling out. Try again shortly.")
        val intent = if (registering) "register" else "sign_in"
        val result = api.request("/auth/email-challenges", "POST", json = JSONObject()
            .put("email", email.trim()).put("intent", intent))
        mutable.value=mutable.value.copy(challengeId=result.getString("challengeId"),challengeEmail=email.trim(),resendAt=System.currentTimeMillis()+result.optInt("cooldownSeconds",60).coerceIn(30,300)*1000L,demoCode=if(BuildConfig.DRIVER_SERVICE_TEST)result.optString("demoCode").takeIf {it.isNotBlank()} else null)
    }
    fun verifyCode(code:String)=work {
        val challenge=mutable.value.challengeId?:return@work
        val result=api.request("/auth/sessions","POST",json=JSONObject().put("challengeId",challenge).put("code",code)
            .put("deviceId",withContext(Dispatchers.IO){sessions.deviceId}).put("rememberDevice",true))
        if(result.opt("simulation")!=BuildConfig.DRIVER_SERVICE_TEST)throw DriverServiceException(503,"Service environment does not match this build.")
        require(result.has("expiresAt"))
        val verifiedSession = DriverSession(result.getString("token"),
            if (result.isNull("expiresAt")) null else result.getString("expiresAt"))
        withContext(Dispatchers.IO) { sessions.save(verifiedSession) }
        session = verifiedSession
        mutable.value=mutable.value.copy(signedIn=true,challengeId=null,demoCode=null)
        loadAccount()
    }
    private suspend fun loadAccount() {
        val activeSession = session ?: return
        val token = activeSession.token
        mutable.value = mutable.value.copy(tripDataCurrent = false, airportTransfers = null, airportTransfersSyncedAt = null)
        val account = api.request("/me", token = token)
        val accountId = account.getJSONObject("driver").getString("id")
        val pending = withContext(Dispatchers.IO) { sessions.savedAction(accountId) != null }
        driverId = accountId
        val eligibility = account.getJSONObject("eligibility")
        mutable.value = mutable.value.copy(eligibility = eligibility, pendingTripAction = pending)

        var failure: Exception? = null
        coroutineScope {
            fun loadSection(path: String, apply: suspend (JSONObject) -> Unit) = launch {
                try {
                    apply(api.request(path, token = token))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    // A failure in one section must leave the others usable. An
                    // authenticated session rejection still takes precedence.
                    val sessionRejected = (error as? DriverServiceException)?.sessionRejected == true
                    if (path == "/support" && !sessionRejected) {
                        mutable.value = mutable.value.copy(supportError = "Support cases could not be refreshed.")
                    }
                    if (sessionRejected || (path !in listOf("/trips", "/airport-transfers") && failure == null)) {
                        failure = error
                    }
                }
            }
            loadSection("/trips") { response -> applyAssignments(response, accountId) }
            if (eligibility.optBoolean("eligible")) {
                loadSection("/airport-transfers") { response ->
                    if (session === activeSession) applyAirportTransfers(response)
                }
            }
            loadSection("/onboarding") { mutable.value = mutable.value.copy(onboarding = it) }
            loadSection("/support") { mutable.value = mutable.value.copy(support = it, supportError = null) }
            loadSection("/earnings", ::applyEarnings)
            loadSection("/wallet") { snapshot ->
                val parsed = WalletSnapshot.fromJson(snapshot)
                mutable.value = mutable.value.copy(wallet = parsed, walletSyncedAt = System.currentTimeMillis(),
                    walletStale = false, walletError = null)
                cacheWallet(snapshot, null)
            }
        }
        failure?.let { throw it }
    }

    private suspend fun applyAssignments(response: JSONObject, accountId: String, isCurrent: () -> Boolean = { true }) {
        val activeSession = session ?: return
        val eligibility = response.getJSONObject("eligibility")
        val snapshot = response.getJSONArray("trips").activeTripSnapshot(accountId)
        tripCacheLock.withLock {
            if (!isCurrent() || session !== activeSession) return
            // A local cache failure does not invalidate the server's assignments.
            withContext(Dispatchers.IO) { runCatching { sessions.saveTrip(activeSession, snapshot) } }
            if (isCurrent() && session === activeSession) {
                mutable.value = mutable.value.copy(eligibility = eligibility, trips = response, tripDataCurrent = true)
            }
        }
    }

    suspend fun refreshAssignments() {
        val activeSession = session ?: return
        val accountId = driverId ?: return
        if (mutable.value.loading || mutable.value.emailSignInOpen == null) return
        val generation = workGeneration

        // A completed command, sign-out or manual refresh takes precedence
        // over a GET that started with the previous state.
        fun stillCurrent() = session === activeSession && generation == workGeneration
        try {
            val response = api.request("/trips", token = activeSession.token)
            if (stillCurrent()) applyAssignments(response, accountId, ::stillCurrent)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (!stillCurrent()) return
            if ((error as? DriverServiceException)?.sessionRejected == true) {
                work { clearSession("Your session expired. Sign in again.") }
            } else {
                mutable.value = mutable.value.copy(tripDataCurrent = false)
            }
        }
    }
    fun changeEmail(){if(!mutable.value.loading)mutable.value=mutable.value.copy(challengeId=null,challengeEmail=null,demoCode=null,error=null,resendAt=0)}
    fun editSupportDraft(category: String, message: String) {
        val activeSession = session ?: return
        if (mutable.value.supportDraft.requestId != null) return
        val draft = SupportDraft(category, message.take(2000))
        mutable.value = mutable.value.copy(supportDraft = draft, supportSent = 0)
        viewModelScope.launch {
            try {
                supportDraftLock.withLock {
                    if (session === activeSession && mutable.value.supportDraft == draft) {
                        withContext(Dispatchers.IO) { sessions.saveSupportDraft(activeSession, draft) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (session === activeSession) {
                    mutable.value = mutable.value.copy(supportError = "This phone could not save your draft.")
                }
            }
        }
    }

    fun refreshSupport() = work {
        val activeSession = session ?: return@work
        try {
            val response = api.request("/support", token = activeSession.token)
            mutable.value = mutable.value.copy(support = response, supportError = null)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if ((error as? DriverServiceException)?.sessionRejected == true) throw error
            mutable.value = mutable.value.copy(supportError = "Support cases could not be refreshed.")
        }
    }

    fun sendSupport() = work {
        val activeSession = session ?: return@work
        val draft = mutable.value.supportDraft
        val pending = draft.copy(
            message = draft.message.trim(),
            requestId = draft.requestId ?: java.util.UUID.randomUUID().toString(),
        )
        supportDraftLock.withLock {
            withContext(Dispatchers.IO) { sessions.saveSupportDraft(activeSession, pending) }
        }
        mutable.value = mutable.value.copy(supportDraft = pending, supportSent = 0)
        val response = try {
            api.request("/support", "POST", activeSession.token, json = JSONObject()
                .put("clientActionId", pending.requestId).put("category", pending.category).put("message", pending.message))
        } catch (error: DriverServiceException) {
            // A rejected request can be edited. A retry after a network or server
            // failure must reuse the saved ID because the case may already exist.
            if (error.status == 400) {
                supportDraftLock.withLock {
                    withContext(Dispatchers.IO) { sessions.saveSupportDraft(activeSession, draft.copy(requestId = null)) }
                }
                mutable.value = mutable.value.copy(supportDraft = draft.copy(requestId = null))
            }
            throw error
        }
        supportDraftLock.withLock {
            withContext(Dispatchers.IO) { sessions.saveSupportDraft(activeSession, SupportDraft()) }
        }
        mutable.value = mutable.value.copy(support = response, supportDraft = SupportDraft(), supportSent = 1, supportError = null)
    }
    fun refresh()=work {
        mutable.value = mutable.value.copy(tripDataCurrent = false)
        serviceStatus()
        loadAccount()
    }
    private fun applyEarnings(statement: JSONObject) {
        require(statement.getString("currency") == "KES" && statement.getString("unit") == "minor")
        mutable.value = mutable.value.copy(earnings = statement)
    }

    fun refreshEarnings() = work {
        val activeSession = session ?: return@work
        applyEarnings(api.request("/earnings", token = activeSession.token))
    }

    fun withdrawEarnings(payoutId: String, destinationVersion: Int) = work {
        val token = session?.token ?: return@work
        val body = JSONObject().put("payoutId", payoutId).put("destinationVersion", destinationVersion)
        try {
            api.request("/payouts", "POST", token, json = body)
        } catch (error: DriverServiceException) {
            if (error.code == "DESTINATION_CHANGED") applyEarnings(api.request("/earnings", token = token))
            throw error
        }
        applyEarnings(api.request("/earnings", token = token))
    }
    private val walletPrefs get() = getApplication<Application>().getSharedPreferences("driver_wallet", android.content.Context.MODE_PRIVATE)
    private var walletJob: Job? = null

    private fun cacheWallet(snapshot: JSONObject, summary: JSONObject?) {
        val editor = walletPrefs.edit().putString("snapshot", snapshot.toString())
            .putLong("syncedAt", System.currentTimeMillis())
        summary?.let { editor.putString("summary", it.toString()) }
        editor.apply()
    }

    /** The last server snapshot, so a driver on a bad connection still sees an
     *  honest, timestamped, read-only copy instead of a zero balance. */
    private fun cachedWallet(): Pair<WalletSnapshot, WalletSummary?>? = runCatching {
        val raw = walletPrefs.getString("snapshot", null) ?: return@runCatching null
        val summary = walletPrefs.getString("summary", null)?.let { WalletSummary.fromJson(JSONObject(it)) }
        WalletSnapshot.fromJson(JSONObject(raw)) to summary
    }.getOrNull()

    private fun walletQuery(type: String?, days: Int?): String {
        val parts = mutableListOf<String>()
        if (type != null) parts += "type=${Uri.encode(type)}"
        if (days != null) parts += "from=${java.time.LocalDate.now(java.time.ZoneId.of("Africa/Nairobi")).minusDays(days.toLong())}"
        return if (parts.isEmpty()) "" else "?" + parts.joinToString("&")
    }

    fun refreshWallet() = refreshWallet(clearError = true)

    private fun refreshWallet(clearError: Boolean) {
        val activeSession = session ?: return
        if (walletJob?.isActive == true) return
        val type = mutable.value.walletFilterType
        val days = mutable.value.walletFilterDays
        walletJob = viewModelScope.launch {
            mutable.value = mutable.value.copy(walletLoading = true,
                walletError = if (clearError) null else mutable.value.walletError)
            try {
                val snapshot = api.request("/wallet", token = activeSession.token)
                val summary = runCatching {
                    api.request("/wallet/summary?period=month", token = activeSession.token)
                }.getOrNull()
                val page = api.request("/wallet/transactions${walletQuery(type, days)}", token = activeSession.token)
                if (session !== activeSession) return@launch
                mutable.value = mutable.value.copy(
                    wallet = WalletSnapshot.fromJson(snapshot),
                    walletSummary = summary?.let { WalletSummary.fromJson(it) } ?: mutable.value.walletSummary,
                    walletLines = WalletPage.fromJson(page).lines,
                    walletNextCursor = WalletPage.fromJson(page).nextCursor,
                    walletSyncedAt = System.currentTimeMillis(), walletStale = false,
                    walletError = if (clearError) null else mutable.value.walletError, walletLoading = false,
                )
                cacheWallet(snapshot, summary)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (session !== activeSession) return@launch
                if ((error as? DriverServiceException)?.sessionRejected == true) {
                    clearSession("Your session expired. Sign in again.")
                    return@launch
                }
                val cached = cachedWallet()
                val syncedAt = walletPrefs.getLong("syncedAt", 0L).takeIf { it > 0 }
                mutable.value = mutable.value.copy(
                    wallet = mutable.value.wallet ?: cached?.first,
                    walletSummary = mutable.value.walletSummary ?: cached?.second,
                    walletSyncedAt = mutable.value.walletSyncedAt ?: syncedAt,
                    walletStale = mutable.value.wallet != null || cached != null,
                    walletLoading = false,
                    walletError = error.message ?: "Your wallet could not be refreshed. Check your connection.",
                )
            }
        }
    }

    fun loadMoreWallet() {
        val cursor = mutable.value.walletNextCursor ?: return
        val activeSession = session ?: return
        val type = mutable.value.walletFilterType
        val days = mutable.value.walletFilterDays
        if (mutable.value.walletLoading) return
        viewModelScope.launch {
            mutable.value = mutable.value.copy(walletLoading = true, walletError = null)
            try {
                val page = WalletPage.fromJson(api.request(
                    "/wallet/transactions${walletQuery(type, days)}${if (walletQuery(type, days).isEmpty()) "?" else "&"}cursor=${Uri.encode(cursor)}",
                    token = activeSession.token,
                ))
                if (session !== activeSession || mutable.value.walletFilterType != type || mutable.value.walletFilterDays != days) return@launch
                val seen = mutable.value.walletLines.map { it.id }.toSet()
                mutable.value = mutable.value.copy(
                    walletLines = mutable.value.walletLines + page.lines.filterNot { it.id in seen },
                    walletNextCursor = page.nextCursor, walletLoading = false,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (session === activeSession && mutable.value.walletFilterType == type && mutable.value.walletFilterDays == days) {
                    mutable.value = mutable.value.copy(walletLoading = false,
                        walletError = error.message ?: "Earlier transactions could not be loaded.")
                }
            }
        }
    }

    fun filterWallet(type: String?, days: Int?) {
        if (type == mutable.value.walletFilterType && days == mutable.value.walletFilterDays) return
        walletJob?.cancel()
        mutable.value = mutable.value.copy(walletFilterType = type, walletFilterDays = days,
            walletLines = emptyList(), walletNextCursor = null)
        refreshWallet()
    }

    /** Submit one withdrawal. The idempotency key is generated once by the
     *  confirmation sheet and reused on retry, so a flaky connection can never
     *  create a second payout. */
    fun submitWalletWithdrawal(amountMinor: Long, clientRequestId: String) {
        val activeSession = session ?: return
        if (mutable.value.withdrawalSubmitting) return
        if (mutable.value.walletStale || mutable.value.walletLoading) {
            mutable.value = mutable.value.copy(walletError = "Refresh your wallet before withdrawing.")
            return
        }
        mutable.value = mutable.value.copy(withdrawalSubmitting = true, walletError = null)
        viewModelScope.launch {
            try {
                val response = api.request("/wallet/withdrawals", "POST", activeSession.token,
                    json = JSONObject().put("amountMinor", amountMinor).put("clientRequestId", clientRequestId))
                if (session !== activeSession) return@launch
                val withdrawal = response.getJSONObject("withdrawal")
                mutable.value = mutable.value.copy(
                    withdrawalSubmitting = false,
                    withdrawalStatus = WithdrawalStatus(
                        reference = withdrawal.optString("reference"),
                        status = withdrawal.optString("status"),
                        amountMinor = withdrawal.optLong("amountMinor"),
                        failureReason = withdrawal.optString("failureReason").takeIf { it.isNotBlank() && it != "null" },
                    ),
                )
                refreshWallet()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (session !== activeSession) return@launch
                if ((error as? DriverServiceException)?.sessionRejected == true) {
                    clearSession("Your session expired. Sign in again.")
                    return@launch
                }
                mutable.value = mutable.value.copy(withdrawalSubmitting = false,
                    walletError = error.message ?: "The withdrawal could not be confirmed. Check its status before retrying.")
                refreshWallet(clearError = false)
            }
        }
    }

    fun clearWithdrawalStatus() { mutable.value = mutable.value.copy(withdrawalStatus = null) }

    fun dismissWalletError() { mutable.value = mutable.value.copy(walletError = null) }

    fun loadWalletStatement() {
        val activeSession = session ?: return
        if (mutable.value.walletStatementLoading) return
        mutable.value = mutable.value.copy(walletStatementLoading = true, walletError = null)
        viewModelScope.launch {
            try {
                val statement = api.request("/wallet/statement", token = activeSession.token)
                if (session === activeSession) {
                    mutable.value = mutable.value.copy(walletStatement = WalletStatement.fromJson(statement),
                        walletStatementLoading = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (session === activeSession) {
                    mutable.value = mutable.value.copy(walletStatementLoading = false,
                        walletError = error.message ?: "Your statement could not be prepared.")
                }
            }
        }
    }

    fun dismissWalletStatement() { mutable.value = mutable.value.copy(walletStatement = null) }

    fun loadEarlierEarnings() = work {
        val statement = mutable.value.earnings ?: return@work
        val cursor = statement.opt("nextCursor") as? String ?: return@work
        val activeSession = session ?: return@work
        val page = api.request("/earnings?cursor=${Uri.encode(cursor)}", token = activeSession.token)
        require(page.getString("currency") == "KES" && page.getString("unit") == "minor")
        val combined = JSONArray()
        val seen = mutableSetOf<String>()
        listOf(statement.getJSONArray("lines"), page.getJSONArray("lines")).forEach { rows ->
            for (index in 0 until rows.length()) {
                val line = rows.getJSONObject(index)
                if (seen.add(line.getString("id"))) combined.put(line)
            }
        }
        val merged = JSONObject(statement.toString())
            .put("lines", combined).put("nextCursor", page.opt("nextCursor") ?: JSONObject.NULL)
        mutable.value = mutable.value.copy(earnings = merged)
    }

    fun payoutDestination(name: String, mpesaNumber: String, expectedVersion: Int, onSaved: () -> Unit) = work {
        if (mutable.value.earnings?.optBoolean("payoutDestinationPhoneEditable") != true) {
            throw DriverServiceException(503, "Mireli’s payout service cannot save a new number yet.")
        }
        val token = session?.token ?: return@work
        val phone = com.mireli.driver.domain.OnboardingPolicy.normalizePhone(mpesaNumber)
            ?: throw DriverServiceException(400, "Use a Kenyan mobile number.")
        val body = JSONObject().put("expectedVersion", expectedVersion).put("accountName", name.trim())
            .put("phoneNumber", phone).put("acknowledged", true)
        try {
            api.request("/payout-destination", "POST", token, json = body)
        } catch (error: DriverServiceException) {
            if (error.code == "DESTINATION_CHANGED") {
                applyEarnings(api.request("/earnings", token = token))
            }
            throw error
        }
        onSaved()
        applyEarnings(api.request("/earnings", token = token))
    }
    fun tripCommand(trip:JSONObject,action:String,details:JSONObject=JSONObject())=work {
        val id=driverId?:throw DriverServiceException(401,"Sign in again.")
        if (!mutable.value.tripDataCurrent) throw DriverServiceException(409, "Refresh assignments before making another trip change.")
        if(withContext(Dispatchers.IO){sessions.savedAction(id)!=null})throw DriverServiceException(409,"Check the saved action before sending another trip change.")
        val body=JSONObject(details.toString()).put("action",action).put("expectedVersion",trip.getInt("version")).put("clientActionId",java.util.UUID.randomUUID().toString())
        val pending=JSONObject().put("path","/trips/${trip.getString("id")}/commands").put("body",body)
        withContext(Dispatchers.IO){sessions.saveAction(id,pending)}
        mutable.value=mutable.value.copy(pendingTripAction=true)
        sendSavedAction(id,pending)
    }
    fun navigationRoute(tripId:String,stageId:String,origin:GeoPoint,avoidFerries:Boolean,onComplete:(Result<JSONObject>)->Unit) {
        val token=session?.token
        if(token==null){onComplete(Result.failure(IllegalStateException("Sign in again to request directions.")));return}
        viewModelScope.launch {
            val result=runCatching {api.request("/navigation/route","POST",token,json=JSONObject()
                .put("tripId",tripId).put("stageId",stageId).put("avoidFerries", avoidFerries).put("origin",JSONObject().put("latitude",origin.latitude).put("longitude",origin.longitude)))}
            onComplete(result)
        }
    }
    suspend fun searchDestinations(query: String, near: GeoPoint?): List<DriverDestination> {
        val token = session?.token ?: error("Sign in again to search for destinations.")
        // Built-in catalog first: it carries the words drivers actually type ("SGR",
        // "ferry", "airport") that the provider's title-only text search can never match,
        // and it keeps common destinations searchable when the provider is unreachable.
        val local = com.mireli.driver.domain.KnownPlaces.search(query, near)
        if (local.isNotEmpty() && com.mireli.driver.domain.KnownPlaces.isStationSearch(query)) return local
        val remote = runCatching {
            val body = JSONObject().put("query", query)
            if (near != null) body.put("latitude", near.latitude).put("longitude", near.longitude)
            val response = api.request("/navigation/search", "POST", token, body)
            val places = response.getJSONArray("places")
            val found = List(places.length()) { index ->
                val place = places.getJSONObject(index)
                DriverDestination(place.getString("id"), place.getString("name"), place.optString("detail"),
                    GeoPoint(place.getDouble("latitude"), place.getDouble("longitude")))
            }.filter { it.point.valid }
            // The provider ranks by text relevance alone, so "SGR" from Mombasa returns Nairobi
            // Terminus first and the driver taps a 500 km destination by accident. Rank anything
            // within driving range ahead of the rest, keeping the provider's order inside each group.
            if (near == null) found
            else {
                val (close, far) = found.partition { com.mireli.driver.domain.distanceMeters(near, it.point) <= 150_000.0 }
                close + far
            }
        }.getOrElse { error ->
            if (error is CancellationException || local.isEmpty()) throw error
            return local
        }
        // Drop provider results that duplicate a catalog place: same name (provider POI
        // points can sit >250 m from the catalog point, e.g. across an airport), or same spot.
        val deduped = remote.filter { provider ->
            local.none {
                it.name.equals(provider.name, ignoreCase = true) ||
                    com.mireli.driver.domain.distanceMeters(it.point, provider.point) < 250.0
            }
        }
        return (local + deduped).take(10)
    }

    suspend fun destinationRoute(origin: GeoPoint, target: GeoPoint, avoidFerries: Boolean): DriverRoute {
        val token = session?.token ?: error("Sign in again to request directions.")
        fun GeoPoint.json() = JSONObject().put("latitude", latitude).put("longitude", longitude)
        val request = JSONObject().put("origin", origin.json()).put("destination", target.json()).put("avoidFerries", avoidFerries)
        val trace = BuildConfig.DEBUG && android.util.Log.isLoggable("MireliRoute", android.util.Log.DEBUG)
        if (trace) android.util.Log.d("MireliRoute", "POST /navigation/destination $request")
        try {
            val response = api.request("/navigation/destination", "POST", token, request)
            if (trace) android.util.Log.d("MireliRoute", "provider=${response.optString("provider")} " +
                "distanceMeters=${response.optInt("distanceMeters")} durationSeconds=${response.optInt("durationSeconds")} " +
                "includesFerry=${response.opt("includesFerry")}")
            return DriverRoute.fromJson(response)
        } catch (error: DriverServiceException) {
            if (trace) android.util.Log.d("MireliRoute", "route failed status=${error.status} code=${error.code}")
            throw error
        }
    }

    internal fun satelliteSessionToken(): String? = session?.token
    fun retryTripAction()=work {
        val id=driverId?:throw DriverServiceException(401,"Sign in again.")
        val pending=withContext(Dispatchers.IO){sessions.savedAction(id)}?:return@work
        sendSavedAction(id,pending)
    }
    private suspend fun sendSavedAction(id:String,pending:JSONObject) {
        val path = pending.getString("path")
        val body = pending.getJSONObject("body")
        try {
            val receipt = api.request(path, "POST", session?.token, json = body)
            if (!receipt.confirmsTripAction(path, body)) {
                throw DriverServiceException(503, "Mireli did not return a matching trip receipt. Check the saved action again.")
            }
        } catch (error: DriverServiceException) {
            if (error.tripActionRejected) {
                withContext(Dispatchers.IO) { sessions.clearAction(id) }
                mutable.value = mutable.value.copy(pendingTripAction = false,
                    tripDataCurrent = mutable.value.tripDataCurrent && error.status !in setOf(403, 404, 409))
            }
            throw error
        }
        withContext(Dispatchers.IO) { sessions.clearAction(id) }
        mutable.value = mutable.value.copy(pendingTripAction = false, tripDataCurrent = false)
        loadAccount()
    }
    fun profile(name:String,plate:String,capacity:String,licence:String,cabType:String,owner:Boolean,phone:String)=work {
        val current=mutable.value.onboarding?:return@work
        val updated=api.request("/onboarding","PUT",session?.token,json=JSONObject().put("expectedVersion",current.getJSONObject("application").getInt("version"))
            .put("fullName",name).put("plate",plate).put("capacity",capacity.toIntOrNull()?:0).put("licenceClass",licence).put("cabType",cabType).put("ownsVehicle",owner).put("phone",phone.trim()))
        mutable.value=mutable.value.copy(onboarding=updated);loadAccount()
    }
    fun upload(type:String,expiry:String,uri:Uri)=work {
        val current=mutable.value.onboarding?:return@work
        val limit = current.getInt("maxDocumentBytes")
        mutable.value = mutable.value.copy(documentUpload = DocumentUpload(type, uploading = true))
        fun fail(message: String) {
            mutable.value = mutable.value.copy(documentUpload = DocumentUpload(type, message = message))
        }
        val updated = try {
            val (mime, bytes) = withContext(Dispatchers.IO) { OnboardingStore.readUpload(getApplication(), uri, limit) }
            api.request("/documents/$type", "POST", session?.token, bytes = bytes, headers = mapOf(
                "Content-Type" to mime,
                "x-application-version" to current.getJSONObject("application").getInt("version").toString(),
                "x-document-expiry" to expiry
            ))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: DriverServiceException) {
            if (error.sessionRejected) throw error
            fail(when {
                error.status == 413 -> "This file is too large. Choose a smaller PDF, JPG or PNG."
                error.code == "STALE_APPLICATION" -> "Refresh your account before uploading this document again."
                error.code in setOf("INVALID_DOCUMENT", "EXPIRED_DOCUMENT", "STORAGE_NOT_CONFIGURED", "STORAGE_NOT_PRIVATE") ->
                    error.message ?: "Mireli could not save this document."
                else -> "Mireli could not confirm this upload. Refresh your account before retrying."
            })
            return@work
        } catch (error: IllegalArgumentException) {
            fail(error.message ?: "Choose a valid PDF, JPG or PNG.")
            return@work
        } catch (_: SecurityException) {
            fail("Access to this file expired. Choose it again.")
            return@work
        } catch (_: java.io.IOException) {
            fail("The upload could not be confirmed. Check your connection and refresh your account before retrying.")
            return@work
        }
        mutable.value = mutable.value.copy(onboarding = updated, eligibility = null, tripDataCurrent = false,
            documentUpload = DocumentUpload(type, uploaded = true, message = "Document received."))
        try {
            loadAccount()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (error is DriverServiceException && error.sessionRejected) throw error
            mutable.value = mutable.value.copy(documentUpload = DocumentUpload(type, uploaded = true,
                message = "Document received. Refresh your account to update your application status."))
        }
    }
    fun removeDocument(id: String) = work {
        val current = mutable.value.onboarding ?: return@work
        val token = session?.token ?: return@work
        val updated = api.request("/documents/$id", "DELETE", token, json = JSONObject()
            .put("expectedVersion", current.getJSONObject("application").getInt("version")))
        mutable.value = mutable.value.copy(onboarding = updated, documentUpload = null)
    }

    fun submit(accepted:Boolean)=work {
        val current=mutable.value.onboarding?:return@work
        val updated=api.request("/onboarding/submissions","POST",session?.token,json=JSONObject().put("expectedVersion",current.getJSONObject("application").getInt("version"))
            .put("policyVersion",current.getString("policyVersion")).put("accepted",accepted))
        mutable.value=mutable.value.copy(onboarding=updated);loadAccount()
    }
    fun signOut()=work {
        val activeSession = session ?: return@work
        var revoked=true
        try {
            api.request("/auth/session", "DELETE", activeSession.token)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            revoked = (error as? DriverServiceException)?.sessionRejected == true
            if (!revoked && activeSession.expiresAt == null) {
                throw DriverServiceException(503, "Could not sign out securely. Check your connection and try again.")
            }
        }
        clearSession(if (revoked) null else "Signed out on this phone. Server revocation could not be confirmed; the session still has its expiry limit.")
    }
    private suspend fun clearSession(message: String?) {
        session = null
        supportDraftLock.withLock {
            tripCacheLock.withLock { withContext(Dispatchers.IO) { sessions.clear() } }
        }
        photo.value = DriverPhoto()
        driverId = null
        val previous = mutable.value
        mutable.value = DriverServiceState(
            emailSignInOpen = previous.emailSignInOpen,
            registrationOpen = previous.registrationOpen,
            serviceMessage = previous.serviceMessage,
            supportEmail = previous.supportEmail,
            supportPhone = previous.supportPhone,
            error = message
        )
    }
}

internal fun JSONObject.confirmsTripAction(path: String, command: JSONObject): Boolean {
    val tripId = optString("tripId")
    val expectedVersion = command.getInt("expectedVersion") + 1
    val phase = when (command.optString("action")) {
        "accept" -> "accepted"
        "decline" -> "declined"
        "arrive", "board", "no_show" -> "at_pickup"
        "start" -> "in_progress"
        "complete" -> "completed"
        else -> return false
    }
    return tripId.isNotBlank() && path == "/trips/$tripId/commands" &&
        opt("version") == expectedVersion && optString("phase") == phase
}
