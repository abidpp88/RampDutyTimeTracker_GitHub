package com.example.rampdutytimetracker
 
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
 
data class Stamp(
    val name: String,
    val time: String? = null
)
 
data class TaskDisplayRow(
    val left: String,
    val right: String? = null,
    val countOnly: Boolean = false
)
 
data class D15Entry(
    val pieces: String = "",
    val time: String = ""
)
 
data class OffloadEntry(
    val startTime: String = "",
    val endTime: String = "",
    val pieces: String = ""
)
 
data class SavedFlight(
    val flightNo: String,
    val departureFlightNo: String = "",
    val sta: String = "",
    val std: String = "",
    val registration: String,
    val aircraft: String,
    val stand: String,
    val date: String,
    val flightDate: String = "",
    val departureDate: String = "",
    val notes: String,
    val taskType: String,
    val timings: Map<String, String>,
    val bagCounts: Map<String, String>,
    val d15Entries: List<D15Entry> = emptyList(),
    val offloadEntries: List<OffloadEntry> = emptyList(),
    val storageIndex: Int,
    val etd: String = "",
    val etdDate: String = "",
    val eta: String = "",
    val etaDate: String = "",
    val mgt: String = "",
    val manualEtd: Boolean = false
)
 
private enum class AppPage {
    HOME,
    FLIGHT_SETUP,
    ACTIVE_FLIGHT,
    HISTORY,
    HISTORY_DETAILS,
    EDIT_SAVED_FLIGHT,
    SHIFT_REPORT,
    TOOLS,
    SETTINGS
}
 
private val Navy = Color(0xFF081C38)
private val RoyalBlue = Color(0xFF1754BD)
private val PaleBlue = Color(0xFFEAF2FF)
private val SoftBlue = Color(0xFFF6F9FF)
 
class MainActivity : ComponentActivity() {
    private val openFlight = mutableStateOf<String?>(null)
    private val unlocked = mutableStateOf(false)
    private val credential = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        unlocked.value = result.resultCode == android.app.Activity.RESULT_OK
    }
    private fun unlockRamp() {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val authenticators = android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
            val biometric = getSystemService(android.hardware.biometrics.BiometricManager::class.java)
            if (biometric.canAuthenticate(authenticators) == android.hardware.biometrics.BiometricManager.BIOMETRIC_SUCCESS) {
                android.hardware.biometrics.BiometricPrompt.Builder(this)
                    .setTitle("Unlock Ramp360")
                    .setAllowedAuthenticators(authenticators)
                    .build().authenticate(android.os.CancellationSignal(), mainExecutor,
                        object : android.hardware.biometrics.BiometricPrompt.AuthenticationCallback() {
                            override fun onAuthenticationSucceeded(result: android.hardware.biometrics.BiometricPrompt.AuthenticationResult) { unlocked.value = true }
                        })
                return
            }
        }
        val manager = getSystemService(android.app.KeyguardManager::class.java)
        val request = manager.createConfirmDeviceCredentialIntent("Unlock Ramp360", "Confirm your device screen lock")
        if (request != null) credential.launch(request)
        else Toast.makeText(this, "Device screen lock unavailable", Toast.LENGTH_LONG).show()
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openFlight.value = intent.getStringExtra("ramp_open_draft")
    }
    override fun onResume() {
        super.onResume()
        RampAlerts.sync(this)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openFlight.value = intent.getStringExtra("ramp_open_draft")
        setContent {
            if (unlocked.value || !getSharedPreferences("ramp_ui_v21", 0).getBoolean("deviceLock", false)) {
                RampDutyApp(openFlight.value) { openFlight.value = null }
            } else {
                MaterialTheme { Surface(Modifier.fillMaxSize()) { Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Ramp360 is locked", style = MaterialTheme.typography.headlineSmall)
                    Button(onClick = { unlockRamp() }) { Text("Unlock with biometrics or device screen lock") }
                } } }
            }
        }
    }
}
 
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RampDutyApp(openDraft: String? = null, onOpened: () -> Unit = {}) {
    val context = LocalContext.current
    val uiPrefs = remember { context.getSharedPreferences("ramp_ui_v21", 0) }
    var deviceLock by remember { mutableStateOf(uiPrefs.getBoolean("deviceLock", false)) }
    var profileName by remember { mutableStateOf(uiPrefs.getString("profileName", "Abid Peediyakkal") ?: "Abid Peediyakkal") }
    var profileRole by remember { mutableStateOf(uiPrefs.getString("profileRole", "Ramp Team Leader") ?: "Ramp Team Leader") }
    var haptic by remember { mutableStateOf(uiPrefs.getBoolean("haptic", true)) }
    var keepScreen by remember { mutableStateOf(uiPrefs.getBoolean("keepScreen", false)) }
    var appearance by remember { mutableStateOf(uiPrefs.getString("appearance", "Light") ?: "Light") }
    var accent by remember { mutableStateOf(uiPrefs.getString("accent", "Blue") ?: "Blue") }
    var singleColumn by remember { mutableStateOf(uiPrefs.getBoolean("singleColumn", false)) }
    var compactHome by remember { mutableStateOf(uiPrefs.getBoolean("compactHome", false)) }
    var showHomeClock by remember { mutableStateOf(uiPrefs.getBoolean("showHomeClock", true)) }
    var showHomeProfile by remember { mutableStateOf(uiPrefs.getBoolean("showHomeProfile", true)) }
    var textScale by remember { mutableStateOf(uiPrefs.getFloat("scale", 1f).coerceIn(0.9f, 1.2f)) }
 
    val arrivalNames = listOf(
        "Task Start",
        "Task End",
        "On Block",
        "Chocks On",
        "Step Start",
        "GPU Start",
        "A/C Start",
        "Hold Open",
        "BY First Bag",
        "BY Last Bag",
        "BT First Bag",
        "BT Last Bag"
    )
 
    val departureNames = listOf(
        "Task Start",
        "Task End",
        "LIR/NOTOC Received",
        "Cargo Received",
        "First Bag Received",
        "D-15 Baggage Received",
        "Last Bag Received",
        "Last Bag Loaded",
        "LIR Handover",
        "Hold Closed",
        "Cabin Door Closed",
        "GPU End",
        "A/C End",
        "Step End",
        "Off Block"
    )
 
    val turnaroundNames = listOf(
        "Task Start",
        "Task End",
        "On Block",
        "Chocks On",
        "Step Start",
        "Step End",
        "GPU Start",
        "GPU End",
        "A/C Start",
        "A/C End",
        "Hold Open",
        "BY First Bag",
        "BY Last Bag",
        "BT First Bag",
        "BT Last Bag",
        "Offload Cmpltd",
        "Ldng Strtd",
        "LIR/NOTOC Received",
        "Cargo Received",
        "First Bag Received",
        "D-15 Baggage Received",
        "Last Bag Received",
        "Last Bag Loaded",
        "LIR Handover",
        "Hold Closed",
        "Cabin Door Closed",
        "Off Block"
    )
 
    val freighterArrivalNames = listOf(
        "Task Start", "Task End", "On Block", "Chocks On",
        "Step Start", "Hold Open", "GPU Start", "A/C Start",
        "LDL Start", "LDL End", "MDL Start", "MDL End",
        "Conveyor Start", "Conveyor End", "Ofldng Start", "Ofldng End"
    )

    val freighterDepartureNames = listOf(
        "Task Start", "Task End", "Step End", "GPU End", "A/C End",
        "Hold Open", "Hold Close", "LDL Start", "LDL End",
        "MDL Start", "MDL End", "Conveyor Start", "Conveyor End",
        "Loading Start", "Loading End", "LIR Received", "Cargo Received", "Chocks Off", "Off Block"
    )

    val freighterTurnaroundNames = listOf(
        "Task Start", "Task End", "On Block", "Chocks On",
        "Step Start", "Step End", "GPU Start", "GPU End", "A/C Start", "A/C End",
        "Hold Open", "Hold Close", "LDL Start", "LDL End", "MDL Start", "MDL End",
        "Conveyor Start", "Conveyor End", "Ofldng Start", "Ofldng End",
        "Loading Start", "Loading End", "LIR Received", "Cargo Received", "Chocks Off", "Off Block"
    )
 
    val allKnownNames = (
        arrivalNames +
            departureNames +
            turnaroundNames +
            freighterArrivalNames +
            freighterDepartureNames +
            freighterTurnaroundNames +
            listOf(
                "Task Started",
                "GPU Disconnected",
                "A/C Disconnected",
                "Step Disconnected",
                "BY First Baggage",
                "BY Last Baggage",
                "BT First Baggage",
                "BT Last Baggage",
                "Last Baggage Received"
            )
        ).distinct()
 
    var page by remember { mutableStateOf(AppPage.HOME) }
    var showSplash by remember { mutableStateOf(true) }
    var selectedTaskType by remember { mutableStateOf("") }
 
    var flightNo by remember { mutableStateOf("") }
    var departureFlightNo by remember { mutableStateOf("") }
    var sta by remember { mutableStateOf("") }
    var std by remember { mutableStateOf("") }
    var etd by remember { mutableStateOf("") }
    var etdDate by remember { mutableStateOf("") }
    var eta by remember { mutableStateOf("") }
    var etaDate by remember { mutableStateOf("") }
    var mgt by remember { mutableStateOf("") }
    var manualEtd by remember { mutableStateOf(false) }
    var alerts by remember { mutableStateOf(true) }
    var registration by remember { mutableStateOf("") }
    var aircraft by remember { mutableStateOf("") }
    var stand by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }
    val todayText = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date())
    var flightDate by remember { mutableStateOf(todayText) }
    var departureDate by remember { mutableStateOf(todayText) }
 
    val templatePrefs = remember { context.getSharedPreferences("ramp_templates_v1", 0) }
    var templates by remember { mutableStateOf(templatePrefs.getString("items", "[]") ?: "[]") }
    var undoStamp by remember { mutableStateOf<Pair<String, Stamp>?>(null) }
    var timelineOpen by remember { mutableStateOf(false) }
    var duplicateWarning by remember { mutableStateOf(false) }
    val stamps = remember { mutableStateListOf<Stamp>() }
    val bagCounts = remember { mutableStateMapOf<String, String>() }
    val d15Entries = remember { mutableStateListOf<D15Entry>() }
    val offloadEntries = remember { mutableStateListOf<OffloadEntry>() }
 
    var shiftStartDate by remember { mutableStateOf(todayText) }
    var shiftEndDate by remember { mutableStateOf(todayText) }
    var shiftStart by remember { mutableStateOf("05:00") }
    var shiftEnd by remember { mutableStateOf("17:00") }
    var showIncompleteOnly by remember { mutableStateOf(false) }
 
    var selectedFlight by remember { mutableStateOf<SavedFlight?>(null) }
    var historyRefreshKey by remember { mutableIntStateOf(0) }
    var historySearch by remember { mutableStateOf("") }
 
    var showMissingWarning by remember { mutableStateOf(false) }
    var missingTimings by remember { mutableStateOf<List<String>>(emptyList()) }
    var flightToDelete by remember { mutableStateOf<SavedFlight?>(null) }
 
    LaunchedEffect(showSplash) {
        if (showSplash) {
            delay(1800)
            showSplash = false
        }
    }
 
    if (showSplash) {
        RampSplashScreen()
        return
    }
 
    fun displayRowsForTask(taskType: String): List<TaskDisplayRow> {
        return when (taskType.uppercase()) {
            "ARRIVAL" -> listOf(
                TaskDisplayRow("Task Start", "Task End"),
                TaskDisplayRow("On Block", "Chocks On"),
                TaskDisplayRow("Step Start"),
                TaskDisplayRow("GPU Start", "A/C Start"),
                TaskDisplayRow("Hold Open"),
                TaskDisplayRow("BY First Bag", "BY Last Bag"),
                TaskDisplayRow("BT First Bag", "BT Last Bag")
            )
 
            "DEPARTURE" -> listOf(
                TaskDisplayRow("Task Start", "Task End"),
                TaskDisplayRow("LIR/NOTOC Received"),
                TaskDisplayRow("Cargo Received", "First Bag Received"),
                TaskDisplayRow("D-15 Baggage Received", countOnly = true),
                TaskDisplayRow("Last Bag Received", "Last Bag Loaded"),
                TaskDisplayRow("LIR Handover"),
                TaskDisplayRow("Hold Closed", "Cabin Door Closed"),
                TaskDisplayRow("GPU End", "A/C End"),
                TaskDisplayRow("Step End"),
                TaskDisplayRow("Off Block")
            )
 
            "TURNAROUND" -> listOf(
                TaskDisplayRow("Task Start", "Task End"),
                TaskDisplayRow("On Block", "Chocks On"),
                TaskDisplayRow("Step Start", "Step End"),
                TaskDisplayRow("GPU Start", "GPU End"),
                TaskDisplayRow("A/C Start", "A/C End"),
                TaskDisplayRow("Hold Open"),
                TaskDisplayRow("BY First Bag", "BY Last Bag"),
                TaskDisplayRow("BT First Bag", "BT Last Bag"),
                TaskDisplayRow("Offload Cmpltd", "Ldng Strtd"),
                TaskDisplayRow("LIR/NOTOC Received"),
                TaskDisplayRow("Cargo Received", "First Bag Received"),
                TaskDisplayRow("D-15 Baggage Received", countOnly = true),
                TaskDisplayRow("Last Bag Received", "Last Bag Loaded"),
                TaskDisplayRow("LIR Handover"),
                TaskDisplayRow("Hold Closed", "Cabin Door Closed"),
                TaskDisplayRow("Off Block")
            )
 
            "FREIGHTER_ARRIVAL" -> listOf(
                TaskDisplayRow("Task Start", "Task End"),
                TaskDisplayRow("On Block", "Chocks On"),
                TaskDisplayRow("Step Start", "Hold Open"),
                TaskDisplayRow("GPU Start", "A/C Start"),
                TaskDisplayRow("LDL Start", "LDL End"),
                TaskDisplayRow("MDL Start", "MDL End"),
                TaskDisplayRow("Conveyor Start", "Conveyor End"),
                TaskDisplayRow("Ofldng Start", "Ofldng End")
            )

            "FREIGHTER_DEPARTURE" -> listOf(
                TaskDisplayRow("Task Start", "Task End"),
                TaskDisplayRow("Step End"),
                TaskDisplayRow("GPU End", "A/C End"),
                TaskDisplayRow("Hold Open", "Hold Close"),
                TaskDisplayRow("LDL Start", "LDL End"),
                TaskDisplayRow("MDL Start", "MDL End"),
                TaskDisplayRow("Conveyor Start", "Conveyor End"),
                TaskDisplayRow("Loading Start", "Loading End"),
                TaskDisplayRow("LIR Received", "Cargo Received"),
                TaskDisplayRow("Chocks Off", "Off Block")
            )

            "FREIGHTER_TURNAROUND" -> listOf(
                TaskDisplayRow("Task Start", "Task End"),
                TaskDisplayRow("On Block", "Chocks On"),
                TaskDisplayRow("Step Start", "Step End"),
                TaskDisplayRow("GPU Start", "GPU End"),
                TaskDisplayRow("A/C Start", "A/C End"),
                TaskDisplayRow("Hold Open", "Hold Close"),
                TaskDisplayRow("LDL Start", "LDL End"),
                TaskDisplayRow("MDL Start", "MDL End"),
                TaskDisplayRow("Conveyor Start", "Conveyor End"),
                TaskDisplayRow("Ofldng Start", "Ofldng End"),
                TaskDisplayRow("Loading Start", "Loading End"),
                TaskDisplayRow("LIR Received", "Cargo Received"),
                TaskDisplayRow("Chocks Off", "Off Block")
            )
 
            else -> emptyList()
        }
    }
 
    fun namesForTask(taskType: String): List<String> {
        return when (taskType.uppercase()) {
            "ARRIVAL" -> arrivalNames
            "DEPARTURE" -> departureNames
            "TURNAROUND" -> turnaroundNames
            "FREIGHTER_ARRIVAL" -> freighterArrivalNames
            "FREIGHTER_DEPARTURE" -> freighterDepartureNames
            "FREIGHTER_TURNAROUND" -> freighterTurnaroundNames
            else -> emptyList()
        }
    }
 
    fun resetForm() {
        undoStamp = null
        flightNo = ""
        departureFlightNo = ""
        sta = ""
        std = ""
        etd = ""
        etdDate = ""
        eta = ""; etaDate = ""; mgt = ""; manualEtd = false
        alerts = true
        registration = ""
        aircraft = ""
        stand = ""
        notes = ""
        flightDate = todayText
        departureDate = todayText
        stamps.clear()
        bagCounts.clear()
        d15Entries.clear()
        offloadEntries.clear()
    }
 
    val draftPrefs = remember { context.getSharedPreferences("ramp_active_drafts_v2", 0) }
    var draftId by remember { mutableStateOf("") }
    var draftRefresh by remember { mutableIntStateOf(0) }
    var lastBackup by remember { mutableStateOf(uiPrefs.getString("lastBackup", "Never") ?: "Never") }
    var pendingBackup by remember { mutableStateOf<JSONObject?>(null) }
    var backupPassword by remember { mutableStateOf("") }
    var backupAction by remember { mutableStateOf("") }
    var encryptedExport by remember { mutableStateOf(false) }
    var encryptedInput by remember { mutableStateOf<String?>(null) }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val ok = runCatching {
                val backup = JSONObject(rampRecoverySnapshot(context))
                context.contentResolver.openOutputStream(uri)?.use { it.write((if (encryptedExport) rampEncrypt(backup.toString(), backupPassword) else backup.toString()).toByteArray(Charsets.UTF_8)) } ?: error("Cannot open file")
            }.isSuccess
            if (ok) { lastBackup = uaeFormat(System.currentTimeMillis(), "dd/MM/yyyy HH:mm"); uiPrefs.edit().putString("lastBackup", lastBackup).apply() }
            Toast.makeText(context, if (ok) "Backup saved" else "Backup failed", Toast.LENGTH_LONG).show()
        }
        backupPassword = ""; encryptedExport = false
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingBackup = runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Cannot read file")
                val envelope = JSONObject(raw)
                if (envelope.optString("format") == "ramp-encrypted-v1") {
                    encryptedInput = raw
                    backupAction = "decrypt"
                    return@rememberLauncherForActivityResult
                }
                val b = envelope
                require(b.getString("format") == "ramp-backup-v1")
                val h = b.getJSONArray("history")
                for (i in 0 until h.length()) { val f = h.getJSONObject(i); require(f.has("flightNo") && f.has("timings")) }
                val d = b.getJSONObject("drafts")
                d.keys().forEach { k -> val x = d.getJSONObject(k); require(x.getString("id") == k && x.has("type")) }
                b
            }.getOrNull()
            if (pendingBackup == null && encryptedInput == null) Toast.makeText(context, "Invalid backup file", Toast.LENGTH_LONG).show()
        }
    }
    fun draftJson(): JSONObject {
        val obj = JSONObject()
        obj.put("id", draftId).put("type", selectedTaskType).put("flight", flightNo)
            .put("departure", departureFlightNo).put("sta", sta).put("std", std)
            .put("etd", etd).put("etdDate", etdDate).put("eta", eta).put("etaDate", etaDate).put("mgt", mgt).put("manualEtd", manualEtd).put("alerts", alerts)
            .put("registration", registration).put("aircraft", aircraft).put("stand", stand)
            .put("notes", notes).put("date", flightDate).put("departureDate", departureDate)
        obj.put("stamps", JSONArray().apply { stamps.forEach { put(JSONObject().put("name", it.name).put("time", it.time ?: "")) } })
        obj.put("counts", JSONObject().apply { bagCounts.forEach { (k,v) -> put(k,v) } })
        obj.put("d15", JSONArray().apply { d15Entries.forEach { put(JSONObject().put("pieces", it.pieces).put("time", it.time)) } })
        obj.put("offload", JSONArray().apply { offloadEntries.forEach { put(JSONObject().put("start", it.startTime).put("end", it.endTime).put("pieces", it.pieces)) } })
        return obj
    }
    fun persistDraft() {
        if (draftId.isNotBlank() && selectedTaskType.isNotBlank()) {
            val value = draftJson().toString()
            if (draftPrefs.getString(draftId, null) != value) {
                if (draftPrefs.edit().putString(draftId, value).commit()) RampAlerts.sync(context)
                else Toast.makeText(context, "Auto save failed", Toast.LENGTH_LONG).show()
            }
        }
    }
    fun resumeDraft(obj: JSONObject) {
        persistDraft()
        selectedFlight = null
        resetForm()
        draftId = obj.getString("id")
        selectedTaskType = obj.optString("type")
        flightNo = obj.optString("flight"); departureFlightNo = obj.optString("departure")
        sta = obj.optString("sta"); std = obj.optString("std"); etd = obj.optString("etd")
        eta = obj.optString("eta"); etaDate = obj.optString("etaDate"); mgt = obj.optString("mgt"); manualEtd = obj.optBoolean("manualEtd", obj.optString("etd").isNotBlank()); etdDate = obj.optString("etdDate"); alerts = obj.optBoolean("alerts", true)
        registration = obj.optString("registration"); aircraft = obj.optString("aircraft")
        stand = obj.optString("stand"); notes = obj.optString("notes")
        flightDate = obj.optString("date", todayText); departureDate = obj.optString("departureDate", todayText)
        val a = obj.optJSONArray("stamps") ?: JSONArray()
        for (i in 0 until a.length()) { val x = a.getJSONObject(i); stamps.add(Stamp(x.getString("name"), x.optString("time").takeIf { it.isNotBlank() })) }
        val c = obj.optJSONObject("counts") ?: JSONObject()
        c.keys().forEach { bagCounts[it] = c.optString(it) }
        val d = obj.optJSONArray("d15") ?: JSONArray()
        for (i in 0 until d.length()) { val x = d.getJSONObject(i); d15Entries.add(D15Entry(x.optString("pieces"), x.optString("time"))) }
        val o = obj.optJSONArray("offload") ?: JSONArray()
        for (i in 0 until o.length()) { val x = o.getJSONObject(i); offloadEntries.add(OffloadEntry(x.optString("start"), x.optString("end"), x.optString("pieces"))) }
        if (stamps.isEmpty()) stamps.addAll(namesForTask(selectedTaskType).map { Stamp(it) })
        page = AppPage.ACTIVE_FLIGHT
    }
    LaunchedEffect(draftId) {
        val key = draftId
        if (key.isNotBlank()) snapshotFlow { draftJson().toString() }.collect { value ->
            if (draftId == key && selectedTaskType.isNotBlank()) persistDraft()
        }
    }

    LaunchedEffect(openDraft) {
        if (openDraft != null) {
            draftPrefs.getString(openDraft, null)?.let { raw ->
                runCatching { JSONObject(raw) }.getOrNull()?.let { resumeDraft(it) }
            }
            onOpened()
        }
    }
    val activity = context as? android.app.Activity
    DisposableEffect(activity, keepScreen, page) {
        val flag = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (keepScreen && page == AppPage.ACTIVE_FLIGHT) activity?.window?.addFlags(flag)
        onDispose { activity?.window?.clearFlags(flag) }
    }
    DisposableEffect(activity) {
        val app = activity?.application
        val callbacks = object : android.app.Application.ActivityLifecycleCallbacks {
            override fun onActivityPaused(a: android.app.Activity) { if (a == activity) persistDraft() }
            override fun onActivityCreated(a: android.app.Activity, b: Bundle?) {}
            override fun onActivityStarted(a: android.app.Activity) {}
            override fun onActivityResumed(a: android.app.Activity) {}
            override fun onActivityStopped(a: android.app.Activity) {}
            override fun onActivitySaveInstanceState(a: android.app.Activity, b: Bundle) { if (a == activity) persistDraft() }
            override fun onActivityDestroyed(a: android.app.Activity) {}
        }
        app?.registerActivityLifecycleCallbacks(callbacks)
        onDispose { app?.unregisterActivityLifecycleCallbacks(callbacks) }
    }
    fun startNewTask(taskType: String) {
        persistDraft()
        selectedTaskType = taskType
        selectedFlight = null
        resetForm()
        draftId = UUID.randomUUID().toString()
        page = AppPage.FLIGHT_SETUP
    }
 
    fun initializeStampsForTask(taskType: String) {
        stamps.clear()
        stamps.addAll(namesForTask(taskType).map { Stamp(it) })
    }
 
    fun currentTime(): String {
        return uaeFormat(System.currentTimeMillis(), "HH:mm")
    }

    fun parseShiftDate(value: String): Calendar? {
        return try {
            val formatter = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).apply { isLenient = false }
            val date = formatter.parse(value) ?: return null
            Calendar.getInstance().apply { time = date }
        } catch (_: Exception) {
            null
        }
    }

    fun showShiftDatePicker(currentValue: String, onSelected: (String) -> Unit) {
        val calendar = parseShiftDate(currentValue) ?: Calendar.getInstance()
        DatePickerDialog(
            context,
            { _, year, month, day ->
                onSelected(String.format(Locale.getDefault(), "%02d/%02d/%04d", day, month + 1, year))
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    fun showFlightDatePicker(currentValue: String, onSelected: (String) -> Unit) {
        val calendar = parseShiftDate(currentValue) ?: Calendar.getInstance()
        DatePickerDialog(
            context,
            { _, year, month, day ->
                onSelected(String.format(Locale.getDefault(), "%02d/%02d/%04d", day, month + 1, year))
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    fun showShiftTimePicker(currentValue: String, onSelected: (String) -> Unit) {
        val parts = currentValue.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0
        TimePickerDialog(
            context,
            { _, h, m -> onSelected(String.format(Locale.getDefault(), "%02d:%02d", h, m)) },
            hour,
            minute,
            true
        ).show()
    }

    fun nextDate(value: String): String {
        val calendar = parseShiftDate(value) ?: Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_MONTH, 1)
        return SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(calendar.time)
    }

    fun shiftWindowMillis(): Pair<Long, Long>? {
        return try {
            val formatter = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).apply { isLenient = false }
            val start = formatter.parse("$shiftStartDate $shiftStart")?.time ?: return null
            val end = formatter.parse("$shiftEndDate $shiftEnd")?.time ?: return null
            if (end < start) null else start to end
        } catch (_: Exception) {
            null
        }
    }
 
    fun displayTime(value: String?): String {
        if (value.isNullOrBlank()) return "—"
        val parts = value.split(":")
        return if (parts.size >= 2) "${parts[0]}:${parts[1]}" else value
    }
 
    fun syncTripStamps() {
        val chocks = stamps.firstOrNull { it.name == "Chocks On" }?.time
        for (kind in listOf("BY", "BT")) {
            if (!bagCounts.containsKey("trip_$kind")) continue
            val trips = readTrips(bagCounts, kind).sortedBy { tripElapsed(chocks, it.time) ?: clockMinutes(it.time) ?: Int.MAX_VALUE }
            for ((label, time) in listOf("First" to trips.firstOrNull()?.time, "Last" to trips.lastOrNull()?.time)) {
                val index = stamps.indexOfFirst { it.name == "$kind $label Bag" }
                if (index >= 0) stamps[index] = stamps[index].copy(time = if (bagCounts["status_$kind"] == "N/A") "N/A" else time)
            }
        }
    }

    fun record(index: Int) {
        if (stamps[index].time == null) {
            undoStamp = draftId to stamps[index]
            stamps[index] = stamps[index].copy(time = currentTime())
            if (haptic) activity?.window?.decorView?.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            syncTripStamps()
            persistDraft()
        }
    }
 
    fun undoLastRecord() {
        val previous = undoStamp ?: return
        if (previous.first != draftId) return
        val index = stamps.indexOfFirst { it.name == previous.second.name }
        if (index >= 0) { stamps[index] = previous.second; syncTripStamps(); persistDraft() }
        undoStamp = null
    }
    fun resetStamp(index: Int) {
        undoStamp = null
        stamps[index] = stamps[index].copy(time = null)
        syncTripStamps()
        persistDraft()
    }
 
    fun editStamp(index: Int) {
        undoStamp = null
        val calendar = Calendar.getInstance()
        val existing = stamps[index].time
        if (!existing.isNullOrBlank()) {
            try {
                val parts = existing.split(":")
                calendar.set(Calendar.HOUR_OF_DAY, parts[0].toInt())
                calendar.set(Calendar.MINUTE, parts[1].toInt())
            } catch (_: Exception) {
            }
        }
 
        TimePickerDialog(
            context,
            { _, hour, minute ->
                val newTime = String.format(Locale.getDefault(), "%02d:%02d", hour, minute)
                stamps[index] = stamps[index].copy(time = newTime)
                syncTripStamps()
                persistDraft()
            },
            calendar.get(Calendar.HOUR_OF_DAY),
            calendar.get(Calendar.MINUTE),
            true
        ).apply {
            setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "N/A") { _, _ ->
                stamps[index] = stamps[index].copy(time = "N/A")
                syncTripStamps()
                persistDraft()
            }
        }.show()
    }
 
    fun secondsBetween(first: String?, last: String?): Long? {
        if (first.isNullOrBlank() || last.isNullOrBlank()) return null
        return try {
            fun toMinutes(value: String): Long {
                val parts = value.split(":")
                return parts[0].toLong() * 60L + parts[1].toLong()
            }
            val startMinutes = toMinutes(first)
            var endMinutes = toMinutes(last)
            if (endMinutes < startMinutes) endMinutes += 24L * 60L
            (endMinutes - startMinutes) * 60L
        } catch (_: Exception) {
            null
        }
    }
 
    fun formatDuration(seconds: Long?): String {
        if (seconds == null) return "—"
        val totalMinutes = seconds / 60
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) "${hours} hr ${minutes} min" else "${minutes} min"
    }
 
    fun getTime(map: Map<String, String>, vararg keys: String): String? {
        for (key in keys) {
            val value = map[key]
            if (!value.isNullOrBlank()) return value
        }
        return null
    }
 
    fun loadHistory(): List<SavedFlight> {
        val prefs = context.getSharedPreferences("ramp_history", 0)
        val data = prefs.getString("flights", "[]") ?: "[]"
        val array = JSONArray(data)
        val list = mutableListOf<SavedFlight>()
 
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val timingsObject = item.optJSONObject("timings") ?: JSONObject()
            val timingsMap = mutableMapOf<String, String>()
            val countsObject = item.optJSONObject("bagCounts") ?: JSONObject()
            val countsMap = mutableMapOf<String, String>()
            val d15List = mutableListOf<D15Entry>()
            val d15Array = item.optJSONArray("d15Entries") ?: JSONArray()
            for (j in 0 until d15Array.length()) {
                val e = d15Array.optJSONObject(j) ?: continue
                d15List.add(D15Entry(e.optString("pieces"), e.optString("time")))
            }
            // Backward compatibility: convert the old single D-15 count to one entry.
            if (d15List.isEmpty()) {
                val oldCount = countsObject.optString("D-15 Baggage Received", "")
                if (oldCount.isNotBlank()) d15List.add(D15Entry(oldCount, ""))
            }
            val offloadList = mutableListOf<OffloadEntry>()
            val offloadArray = item.optJSONArray("offloadEntries") ?: JSONArray()
            for (j in 0 until offloadArray.length()) {
                val e = offloadArray.optJSONObject(j) ?: continue
                offloadList.add(OffloadEntry(e.optString("startTime"), e.optString("endTime"), e.optString("pieces")))
            }
 
            val keys = timingsObject.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                timingsMap[key] = timingsObject.optString(key, "")
            }
 
            if (timingsMap["Task Start"].isNullOrBlank() && !timingsMap["Task Started"].isNullOrBlank()) {
                timingsMap["Task Start"] = timingsMap["Task Started"] ?: ""
            }
            allKnownNames.forEach { name ->
                if (!timingsMap.containsKey(name)) timingsMap[name] = ""
            }
 
            val countKeys = countsObject.keys()
            while (countKeys.hasNext()) {
                val key = countKeys.next()
                countsMap[key] = countsObject.optString(key, "")
            }
 
            var taskType = item.optString("taskType", "")
            if (taskType.isBlank()) taskType = "TURNAROUND"
            if (taskType == "FREIGHTER") taskType = "FREIGHTER_TURNAROUND"
 
            list.add(
                SavedFlight(
                    flightNo = item.optString("flightNo"),
                    departureFlightNo = item.optString("departureFlightNo", ""),
                    sta = item.optString("sta", ""),
                    std = item.optString("std", ""),
                    registration = item.optString("registration"),
                    aircraft = item.optString("aircraft"),
                    stand = item.optString("stand"),
                    date = item.optString("date"),
                    flightDate = item.optString("flightDate", item.optString("date").take(10)),
                    departureDate = item.optString("departureDate", item.optString("flightDate", item.optString("date").take(10))),
                    notes = item.optString("notes"),
                    taskType = taskType,
                    timings = timingsMap,
                    bagCounts = countsMap,
                    d15Entries = d15List,
                    offloadEntries = offloadList,
                    storageIndex = i,
                    etd = item.optString("etd"),
                    etdDate = item.optString("etdDate"), eta = item.optString("eta"), etaDate = item.optString("etaDate"), mgt = item.optString("mgt"), manualEtd = item.optBoolean("manualEtd", item.optString("etd").isNotBlank())
                )
            )
        }
 
        return list.reversed()
    }
 
    fun writeFlightToJson(
        obj: JSONObject,
        taskType: String,
        flightNumber: String,
        departureFlightNumber: String,
        staTime: String,
        stdTime: String,
        reg: String,
        aircraftType: String,
        standNumber: String,
        dateText: String,
        flightDateText: String,
        departureDateText: String,
        notesText: String,
        stampList: List<Stamp>,
        counts: Map<String, String>,
        d15List: List<D15Entry>,
        offloadList: List<OffloadEntry>
    ) {
        obj.put("flightNo", flightNumber)
        obj.put("departureFlightNo", departureFlightNumber)
        obj.put("sta", staTime)
        obj.put("std", stdTime)
        val target = if (taskType.endsWith("ARRIVAL")) null else effectiveDeparture(taskType, stdTime, departureDateText, staTime, flightDateText, eta, etaDate, mgt, manualEtd, etd, etdDate, stampList.associate { it.name to (it.time ?: "") })
        obj.put("etd", if (taskType.endsWith("ARRIVAL")) "" else target?.let { uaeFormat(it, "HH:mm") } ?: etd)
        obj.put("etdDate", target?.let { uaeFormat(it, "dd/MM/yyyy") } ?: etdDate.ifBlank { departureDateText })
        obj.put("eta", eta).put("etaDate", etaDate).put("mgt", mgt).put("manualEtd", manualEtd)
        obj.put("registration", reg)
        obj.put("aircraft", aircraftType)
        obj.put("stand", standNumber)
        obj.put("date", dateText)
        obj.put("flightDate", flightDateText)
        obj.put("departureDate", departureDateText)
        obj.put("notes", notesText)
        obj.put("taskType", taskType)
 
        val timings = JSONObject()
        stampList.forEach {
            timings.put(it.name, it.time ?: "")
        }
        obj.put("timings", timings)
 
        val countJson = JSONObject()
        counts.forEach { (name, count) ->
            countJson.put(name, count)
        }
        obj.put("bagCounts", countJson)
 
        val d15Json = JSONArray()
        d15List.forEach { entry ->
            d15Json.put(JSONObject().apply {
                put("pieces", entry.pieces)
                put("time", entry.time)
            })
        }
        obj.put("d15Entries", d15Json)
 
        val offloadJson = JSONArray()
        offloadList.forEach { entry ->
            offloadJson.put(JSONObject().apply {
                put("startTime", entry.startTime)
                put("endTime", entry.endTime)
                put("pieces", entry.pieces)
            })
        }
        obj.put("offloadEntries", offloadJson)
    }
 
    fun saveNewFlight() {
        val prefs = context.getSharedPreferences("ramp_history", 0)
        val oldData = prefs.getString("flights", "[]") ?: "[]"
        val array = JSONArray(oldData)
        val obj = JSONObject()
 
        val dateText = SimpleDateFormat(
            "dd/MM/yyyy HH:mm",
            Locale.getDefault()
        ).format(Date())
 
        writeFlightToJson(
            obj = obj,
            taskType = selectedTaskType,
            flightNumber = flightNo,
            departureFlightNumber = departureFlightNo,
            staTime = sta,
            stdTime = std,
            reg = registration,
            aircraftType = aircraft,
            standNumber = stand,
            dateText = dateText,
            flightDateText = flightDate,
            departureDateText = if (selectedTaskType == "TURNAROUND" || selectedTaskType == "FREIGHTER_TURNAROUND") departureDate else flightDate,
            notesText = notes,
            stampList = stamps,
            counts = bagCounts,
            d15List = d15Entries,
            offloadList = offloadEntries
        )
 
        obj.put("draftId", draftId).put("alerts", alerts)
        val existing = (0 until array.length()).firstOrNull { draftId.isNotBlank() && array.optJSONObject(it)?.optString("draftId") == draftId }
        if (existing == null) array.put(obj) else array.put(existing, obj)
        if (!prefs.edit().putString("flights", array.toString()).commit()) {
            Toast.makeText(context, "Save failed; draft retained", Toast.LENGTH_LONG).show()
            return
        }
 
        Toast.makeText(
            context,
            "Flight Saved Successfully",
            Toast.LENGTH_SHORT
        ).show()
 
        draftPrefs.edit().remove(draftId).commit()
        RampAlerts.sync(context)
        draftId = ""
        draftRefresh++
        resetForm()
        selectedTaskType = ""
        page = AppPage.HOME
        historyRefreshKey++
    }
 
    fun updateSavedFlight() {
        val original = selectedFlight ?: return
        val prefs = context.getSharedPreferences("ramp_history", 0)
        val oldData = prefs.getString("flights", "[]") ?: "[]"
        val array = JSONArray(oldData)
 
        if (original.storageIndex !in 0 until array.length()) {
            Toast.makeText(
                context,
                "Unable to update this flight",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
 
        val updated = JSONObject()
 
        writeFlightToJson(
            obj = updated,
            taskType = selectedTaskType,
            flightNumber = flightNo,
            departureFlightNumber = departureFlightNo,
            staTime = sta,
            stdTime = std,
            reg = registration,
            aircraftType = aircraft,
            standNumber = stand,
            dateText = original.date,
            flightDateText = flightDate,
            departureDateText = if (selectedTaskType == "TURNAROUND" || selectedTaskType == "FREIGHTER_TURNAROUND") departureDate else flightDate,
            notesText = notes,
            stampList = stamps,
            counts = bagCounts,
            d15List = d15Entries,
            offloadList = offloadEntries
        )
 
        updated.put("draftId", array.optJSONObject(original.storageIndex)?.optString("draftId") ?: "").put("alerts", array.optJSONObject(original.storageIndex)?.optBoolean("alerts", true) ?: true)
        val previous = array.getJSONObject(original.storageIndex)
        array.put(original.storageIndex, updated)
        if (!prefs.edit().putString("flights", array.toString()).commit()) {
            Toast.makeText(context, "Update failed", Toast.LENGTH_LONG).show()
            return
        }
        rampRecordEdit(context, previous, updated)
        RampAlerts.sync(context)
 
        Toast.makeText(
            context,
            "Flight Updated Successfully",
            Toast.LENGTH_SHORT
        ).show()
 
        selectedFlight = loadHistory().firstOrNull { it.storageIndex == original.storageIndex }
        historyRefreshKey++
        page = AppPage.HISTORY_DETAILS
    }
 
    fun deleteFlight(flight: SavedFlight) {
        val prefs = context.getSharedPreferences("ramp_history", 0)
        val data = prefs.getString("flights", "[]") ?: "[]"
        val array = JSONArray(data)
 
        if (flight.storageIndex in 0 until array.length()) {
            val deleted = array.getJSONObject(flight.storageIndex)
            val trash = context.getSharedPreferences("ramp_recovery", 0)
            val bin = JSONArray(trash.getString("records", "[]") ?: "[]")
            bin.put(deleted)
            if (!trash.edit().putString("records", bin.toString()).commit()) {
                Toast.makeText(context, "Recovery save failed; flight retained", Toast.LENGTH_LONG).show(); return
            }
            array.remove(flight.storageIndex)
            prefs.edit().putString("flights", array.toString()).apply()
            RampAlerts.sync(context)
 
            Toast.makeText(
                context,
                "Flight deleted",
                Toast.LENGTH_SHORT
            ).show()
        }
 
        flightToDelete = null
        selectedFlight = null
        historyRefreshKey++
        page = AppPage.HISTORY
    }
 
    // Clock-only records do not carry actual event dates. Use nearest-day difference.
    fun departureVariance(f: SavedFlight, revised: Boolean = false): Long? {
        if (!f.taskType.endsWith("DEPARTURE") && !f.taskType.endsWith("TURNAROUND")) return null
        // Chocks Off is not necessarily actual off-block; do not use it for OTP.
        val actual = f.timings["Off Block"] ?: return null
        fun minute(t: String): Long? {
            val parts = t.split(":")
            if (parts.size != 2) return null
            val h = parts[0].toLongOrNull() ?: return null
            val m = parts[1].toLongOrNull() ?: return null
            if (h !in 0L..23L || m !in 0L..59L) return null
            return h * 60 + m
        }
        val a = minute(actual) ?: return null
        val b = minute(if (revised) f.etd else f.std) ?: return null
        if (revised && f.etdDate.isNotBlank() && f.etdDate != f.departureDate.ifBlank { f.flightDate }) return null
        return ((a - b + 2160) % 1440) - 720
    }
    fun departureResult(f: SavedFlight, revised: Boolean = false): String {
        val v = departureVariance(f, revised) ?: return "Not recorded"
        return when { v > 0 -> "$v min late"; v < 0 -> "${-v} min early"; else -> if (revised) "On ETD" else "On STD" }
    }

    fun buildFlightReport(flight: SavedFlight): String {
        val visibleNames = (namesForTask(flight.taskType) + flight.timings.keys.filter { it.startsWith("Custom: ") }).distinct()
 
        val chocksOn = getTime(flight.timings, "Chocks On")
        val onBlock = getTime(flight.timings, "On Block")
        val offBlock = getTime(flight.timings, "Off Block")
 
        val byFirst = getTime(
            flight.timings,
            "BY First Bag",
            "BY First Baggage"
        )
        val byLast = getTime(
            flight.timings,
            "BY Last Bag",
            "BY Last Baggage"
        )
        val btFirst = getTime(
            flight.timings,
            "BT First Bag",
            "BT First Baggage"
        )
        val btLast = getTime(
            flight.timings,
            "BT Last Bag",
            "BT Last Baggage"
        )
 
        return buildString {
            appendLine("Ramp360")
            appendLine()
            appendLine("Task: ${flight.taskType}")
            if (flight.taskType == "TURNAROUND" || flight.taskType == "FREIGHTER_TURNAROUND") {
                appendLine("Arrival Flight#: ${flight.flightNo}")
                appendLine("STA: ${flight.sta.ifBlank { "—" }}")
                appendLine("Departure Flight#: ${flight.departureFlightNo.ifBlank { "—" }}")
                appendLine("STD: ${flight.std.ifBlank { "—" }}")
            } else {
                appendLine("Flight: ${flight.flightNo}")
                if (flight.taskType == "ARRIVAL") appendLine("STA: ${flight.sta.ifBlank { "—" }}")
                if (flight.taskType == "DEPARTURE") appendLine("STD: ${flight.std.ifBlank { "—" }}")
                if (flight.taskType == "FREIGHTER_ARRIVAL") appendLine("STA: ${flight.sta.ifBlank { "—" }}")
                if (flight.taskType == "FREIGHTER_DEPARTURE") appendLine("STD: ${flight.std.ifBlank { "—" }}")
            }
            appendLine("Registration: ${flight.registration}")
            appendLine("Aircraft: ${flight.aircraft}")
            appendLine("Stand: ${flight.stand}")
            appendLine("Date: ${flight.date}")
            appendLine()
            val reportTaskStart = getTime(flight.timings, "Task Start", "Task Started")
        val reportTaskEnd = getTime(flight.timings, "Task End")
        appendLine("Total Task Duration: ${formatDuration(secondsBetween(reportTaskStart, reportTaskEnd))}")
        appendLine()
        if (flight.taskType.endsWith("DEPARTURE") || flight.taskType.endsWith("TURNAROUND")) appendLine("Off-block vs STD: ${departureResult(flight)}")
        if (flight.etd.isNotBlank()) appendLine("Revised ETD: ${flight.etdDate} ${flight.etd} • Off-block vs ETD: ${departureResult(flight, true)}")
        groundReport(flight).forEach { (k,v) -> appendLine("$k: $v") }
            appendLine("Recorded Timings")
 
            visibleNames.forEach { name ->
                val time = displayTime(flight.timings[name])
                val count = flight.bagCounts[name]?.takeIf { it.isNotBlank() }
 
                if (count != null) {
                    appendLine("$name: $time • Count: $count")
                } else {
                    appendLine("$name: $time")
                }
            }
 
            if (flight.taskType == "DEPARTURE" || flight.taskType == "TURNAROUND") {
            appendLine()
            appendLine("D-15 Bags Received")
            if (flight.d15Entries.isEmpty()) appendLine("No D-15 entries")
            flight.d15Entries.forEachIndexed { index, entry ->
                appendLine("${index + 1}. ${entry.pieces.ifBlank { "—" }} pcs • ${entry.time.ifBlank { "—" }}")
            }
            appendLine("Total D-15 Bags: ${flight.d15Entries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs")
            appendLine()
            appendLine("Bags Offload")
            if (flight.offloadEntries.isEmpty()) appendLine("No offload entries")
            flight.offloadEntries.forEachIndexed { index, entry ->
                appendLine("${index + 1}. ${entry.startTime.ifBlank { "—" }} → ${entry.endTime.ifBlank { "—" }} • ${entry.pieces.ifBlank { "—" }} pcs")
            }
            appendLine("Total Offloaded: ${flight.offloadEntries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs")
        }
 
        if (flight.taskType == "ARRIVAL" || flight.taskType == "TURNAROUND") {
                appendLine()
                appendLine("Baggage Bay Departure Performance (from Chocks On)")
                tripReport(flight).forEach { (k,v) -> appendLine("$k: $v") }
                appendLine(
                    "Local (BY) First Bag: ${
                        formatDuration(secondsBetween(chocksOn, byFirst))
                    }"
                )
                appendLine(
                    "Local (BY) Last Bag: ${
                        formatDuration(secondsBetween(chocksOn, byLast))
                    }"
                )
                appendLine(
                    "Transfer (BT) First Bag: ${
                        formatDuration(secondsBetween(chocksOn, btFirst))
                    }"
                )
                appendLine(
                    "Transfer (BT) Last Bag: ${
                        formatDuration(secondsBetween(chocksOn, btLast))
                    }"
                )
            }
 
            if (flight.taskType == "TURNAROUND") {
                appendLine()
                appendLine(
                    "Turnaround: ${
                        formatDuration(secondsBetween(onBlock, offBlock))
                    }"
                )
            }
 
            if (flight.taskType.startsWith("FREIGHTER_")) {
                appendLine()
                appendLine("Freighter Task Durations")
                listOf(
                    "LDL" to ("LDL Start" to "LDL End"),
                    "MDL" to ("MDL Start" to "MDL End"),
                    "Conveyor" to ("Conveyor Start" to "Conveyor End"),
                    "Offloading" to ("Ofldng Start" to "Ofldng End"),
                    "Loading" to ("Loading Start" to "Loading End")
                ).forEach { (label, pair) ->
                    val a = getTime(flight.timings, pair.first)
                    val b = getTime(flight.timings, pair.second)
                    if (!a.isNullOrBlank() || !b.isNullOrBlank()) appendLine("$label: ${formatDuration(secondsBetween(a, b))}")
                }
                if (flight.taskType == "FREIGHTER_TURNAROUND") {
                    appendLine("Freighter Turnaround (On Block → Chocks Off): ${formatDuration(secondsBetween(getTime(flight.timings, "On Block"), getTime(flight.timings, "Chocks Off")))}")
                }
            }

            appendLine()
            appendLine(
                "Notes: ${
                    flight.notes.takeIf { it.isNotBlank() } ?: "No notes"
                }"
            )
        }
    }
 
    fun copyFlightReport(flight: SavedFlight) {
        val clipboard =
            context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
 
        clipboard.setPrimaryClip(
            ClipData.newPlainText(
                "Flight Report",
                buildFlightReport(flight)
            )
        )
 
        Toast.makeText(
            context,
            "Flight details copied",
            Toast.LENGTH_SHORT
        ).show()
    }
 
    fun shareFlightReport(flight: SavedFlight) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(
                Intent.EXTRA_SUBJECT,
                "Flight Report - ${flight.flightNo}"
            )
            putExtra(
                Intent.EXTRA_TEXT,
                buildFlightReport(flight)
            )
        }
 
        context.startActivity(
            Intent.createChooser(intent, "Share Flight Report")
        )
    }
 
    fun shareFlightAsPdf(flight: SavedFlight) {
        try {
            val pdf = PdfDocument()
 
            val pageWidth = 595
            val pageHeight = 842
            val margin = 36f
            val contentWidth = pageWidth - (margin * 2)
 
            val navy = AndroidColor.rgb(11, 42, 120)
            val blue = AndroidColor.rgb(18, 63, 175)
            val paleBlue = AndroidColor.rgb(234, 242, 255)
            val lightGrey = AndroidColor.rgb(245, 247, 250)
            val midGrey = AndroidColor.rgb(110, 118, 130)
            val dark = AndroidColor.rgb(25, 31, 43)
            val white = AndroidColor.WHITE
 
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = white
                textSize = 22f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
 
            val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = AndroidColor.rgb(220, 230, 255)
                textSize = 11f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
 
            val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = navy
                textSize = 12f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
 
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = midGrey
                textSize = 9.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
 
            val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = dark
                textSize = 11f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
 
            val valueBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = navy
                textSize = 11f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
 
            val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = midGrey
                textSize = 8.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
 
            var pageNumber = 1
            var page = pdf.startPage(
                PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
            )
            var canvas = page.canvas
            var y = 0f
 
            fun drawPageHeader() {
                canvas.drawRect(0f, 0f, pageWidth.toFloat(), 92f, Paint().apply {
                    color = navy
                })
 
                canvas.drawText(
                    "RAMP360",
                    margin,
                    38f,
                    titlePaint
                )
 
                canvas.drawText(
                    "${flight.taskType} • FLIGHT REPORT",
                    margin,
                    59f,
                    subtitlePaint
                )
 
                canvas.drawText(
                    "Flight ${flight.flightNo}",
                    pageWidth - margin - 105f,
                    38f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = white
                        textSize = 13f
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    }
                )
 
                canvas.drawText(
                    "Generated from saved ramp timings",
                    pageWidth - margin - 155f,
                    59f,
                    smallPaint.apply { color = AndroidColor.rgb(220, 230, 255) }
                )
 
                y = 108f
            }
 
            fun drawFooter() {
                val footerY = pageHeight - 24f
                canvas.drawLine(
                    margin,
                    footerY - 10f,
                    pageWidth - margin,
                    footerY - 10f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.rgb(220, 225, 233)
                        strokeWidth = 1f
                    }
                )
                canvas.drawText(
                    "Ramp360",
                    margin,
                    footerY,
                    smallPaint.apply { color = midGrey }
                )
                canvas.drawText(
                    "Page $pageNumber",
                    pageWidth - margin - 38f,
                    footerY,
                    smallPaint
                )
            }
 
            fun newPageIfNeeded(requiredHeight: Float) {
                if (y + requiredHeight > pageHeight - 54f) {
                    drawFooter()
                    pdf.finishPage(page)
                    pageNumber++
                    page = pdf.startPage(
                        PdfDocument.PageInfo.Builder(
                            pageWidth,
                            pageHeight,
                            pageNumber
                        ).create()
                    )
                    canvas = page.canvas
                    drawPageHeader()
                }
            }
 
            fun sectionTitle(title: String) {
                newPageIfNeeded(22f)
                canvas.drawRoundRect(
                    RectF(margin, y, pageWidth - margin, y + 21f),
                    8f,
                    8f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply { color = paleBlue }
                )
                canvas.drawText(title, margin + 12f, y + 15f, sectionPaint)
                y += 28f
            }
 
            fun infoRow(label1: String, value1: String, label2: String, value2: String) {
                newPageIfNeeded(42f)
                val half = contentWidth / 2f
 
                canvas.drawText(label1.uppercase(), margin + 10f, y + 11f, labelPaint)
                canvas.drawText(value1, margin + 10f, y + 25f, valueBoldPaint)
 
                canvas.drawText(label2.uppercase(), margin + half + 10f, y + 11f, labelPaint)
                canvas.drawText(value2, margin + half + 10f, y + 25f, valueBoldPaint)
 
                canvas.drawLine(
                    margin,
                    y + 33f,
                    pageWidth - margin,
                    y + 33f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.rgb(230, 233, 239)
                        strokeWidth = 1f
                    }
                )
 
                y += 38f
            }
 
            fun timingRow(name: String, time: String, count: String?) {
                newPageIfNeeded(22f)
 
                if (((y / 28f).toInt() % 2) == 0) {
                    canvas.drawRect(
                        margin,
                        y - 4f,
                        pageWidth - margin,
                        y + 16f,
                        Paint().apply { color = lightGrey }
                    )
                }
 
                canvas.drawText(name, margin + 10f, y + 10f, valuePaint)
 
                val display = if (count.isNullOrBlank()) {
                    time
                } else {
                    "$time   •   Count: $count"
                }
 
                canvas.drawText(
                    display,
                    pageWidth - margin - 150f,
                    y + 10f,
                    valueBoldPaint
                )
 
                y += 20f
            }
 
            fun performanceRow(label: String, value: String) {
                newPageIfNeeded(25f)
                canvas.drawRoundRect(
                    RectF(margin, y, pageWidth - margin, y + 21f),
                    7f,
                    7f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = AndroidColor.rgb(248, 250, 255)
                    }
                )
                canvas.drawText(label, margin + 10f, y + 14f, valuePaint)
                canvas.drawText(
                    value,
                    pageWidth - margin - 115f,
                    y + 14f,
                    valueBoldPaint
                )
                y += 25f
            }
 
            drawPageHeader()
 
            sectionTitle("FLIGHT INFORMATION")
            if (flight.taskType == "TURNAROUND") {
                infoRow("Arrival Flight#", flight.flightNo, "STA", flight.sta.ifBlank { "—" })
                infoRow("Departure Flight#", flight.departureFlightNo.ifBlank { "—" }, "STD", flight.std.ifBlank { "—" })
            } else if (flight.taskType == "ARRIVAL") {
                infoRow("Flight#", flight.flightNo, "STA", flight.sta.ifBlank { "—" })
            } else if (flight.taskType == "FREIGHTER_ARRIVAL") {
                infoRow("Flight#", flight.flightNo, "STA", flight.sta.ifBlank { "—" })
            } else if (flight.taskType == "FREIGHTER_DEPARTURE") {
                infoRow("Flight#", flight.flightNo, "STD", flight.std.ifBlank { "—" })
            } else if (flight.taskType == "FREIGHTER_TURNAROUND") {
                infoRow("Arrival Flight#", flight.flightNo, "STA", flight.sta.ifBlank { "—" })
                infoRow("Departure Flight#", flight.departureFlightNo.ifBlank { "—" }, "STD", flight.std.ifBlank { "—" })
            } else {
                infoRow("Flight#", flight.flightNo, "STD", flight.std.ifBlank { "—" })
            }
            infoRow("A/C Regi:", flight.registration, "A/C Type", flight.aircraft)
            infoRow("Stand", flight.stand, "Date", flight.date)
            val taskStartPdf = getTime(flight.timings, "Task Start", "Task Started")
            val taskEndPdf = getTime(flight.timings, "Task End")
            infoRow("Task Start", displayTime(taskStartPdf), "Task End", displayTime(taskEndPdf))
            infoRow("Total Task Duration", formatDuration(secondsBetween(taskStartPdf, taskEndPdf)), "", "")
 
            groundReport(flight).forEach { (k,v) -> performanceRow(k,v) }
            sectionTitle("RECORDED TIMINGS")
            val visibleNames = (namesForTask(flight.taskType) + flight.timings.keys.filter { it.startsWith("Custom: ") }).distinct()
 
            visibleNames.filter { it != "D-15 Baggage Received" }.forEach { name ->
                val time = displayTime(flight.timings[name])
                val count = flight.bagCounts[name]?.takeIf { it.isNotBlank() }
                timingRow(name, time, count)
            }
 
            if (flight.taskType == "DEPARTURE" || flight.taskType == "TURNAROUND") {
                y += 4f
            sectionTitle("D-15 BAGS RECEIVED")
            flight.d15Entries.forEachIndexed { index, entry ->
                performanceRow("Batch ${index + 1} • ${entry.time.ifBlank { "—" }}", "${entry.pieces.ifBlank { "—" }} pcs")
            }
            performanceRow("Total D-15 Bags", "${flight.d15Entries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs")
 
            y += 4f
            sectionTitle("BAGS OFFLOAD")
            flight.offloadEntries.forEachIndexed { index, entry ->
                performanceRow("${index + 1}. ${entry.startTime.ifBlank { "—" }} → ${entry.endTime.ifBlank { "—" }}", "${entry.pieces.ifBlank { "—" }} pcs")
            }
            performanceRow("Total Offloaded", "${flight.offloadEntries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs")
        }
 
            if (flight.taskType == "ARRIVAL" || flight.taskType == "TURNAROUND") {
                val chocksOn = getTime(flight.timings, "Chocks On")
                val byFirst = getTime(
                    flight.timings,
                    "BY First Bag",
                    "BY First Baggage"
                )
                val byLast = getTime(
                    flight.timings,
                    "BY Last Bag",
                    "BY Last Baggage"
                )
                val btFirst = getTime(
                    flight.timings,
                    "BT First Bag",
                    "BT First Baggage"
                )
                val btLast = getTime(
                    flight.timings,
                    "BT Last Bag",
                    "BT Last Baggage"
                )
 
                y += 4f
                sectionTitle("BAGGAGE BAY DEPARTURE • FROM CHOCKS ON")
                tripReport(flight).forEach { (k,v) -> performanceRow(k,v) }
 
                performanceRow(
                    "Local (BY) • First Bag",
                    formatDuration(secondsBetween(chocksOn, byFirst))
                )
                performanceRow(
                    "Local (BY) • Last Bag",
                    formatDuration(secondsBetween(chocksOn, byLast))
                )
                performanceRow(
                    "Transfer (BT) • First Bag",
                    formatDuration(secondsBetween(chocksOn, btFirst))
                )
                performanceRow(
                    "Transfer (BT) • Last Bag",
                    formatDuration(secondsBetween(chocksOn, btLast))
                )
            }
 
            if (flight.taskType == "TURNAROUND") {
                val onBlock = getTime(flight.timings, "On Block")
                val offBlock = getTime(flight.timings, "Off Block")
 
                y += 8f
                sectionTitle("TURNAROUND PERFORMANCE")
                performanceRow(
                    "On Block → Off Block",
                    formatDuration(secondsBetween(onBlock, offBlock))
                )
            }
 
            if (flight.taskType.startsWith("FREIGHTER_")) {
                y += 4f
                sectionTitle("FREIGHTER TASK DURATIONS")
                listOf(
                    "LDL" to ("LDL Start" to "LDL End"),
                    "MDL" to ("MDL Start" to "MDL End"),
                    "Conveyor" to ("Conveyor Start" to "Conveyor End"),
                    "Offloading" to ("Ofldng Start" to "Ofldng End"),
                    "Loading" to ("Loading Start" to "Loading End")
                ).forEach { (label, pair) ->
                    val a = getTime(flight.timings, pair.first)
                    val b = getTime(flight.timings, pair.second)
                    if (!a.isNullOrBlank() || !b.isNullOrBlank()) performanceRow(label, formatDuration(secondsBetween(a, b)))
                }
                if (flight.taskType == "FREIGHTER_TURNAROUND") {
                    performanceRow("On Block → Chocks Off", formatDuration(secondsBetween(getTime(flight.timings, "On Block"), getTime(flight.timings, "Chocks Off"))))
                }
            }

            y += 4f
            if (flight.taskType.endsWith("DEPARTURE") || flight.taskType.endsWith("TURNAROUND")) {
                newPageIfNeeded(if (flight.etd.isNotBlank()) 106f else 55f)
                sectionTitle("DEPARTURE PERFORMANCE")
                performanceRow("Off-block vs STD", departureResult(flight))
                if (flight.etd.isNotBlank()) {
                    performanceRow("Revised ETD ${flight.etdDate}", flight.etd)
                    performanceRow("Off-block vs ETD", departureResult(flight, true))
                }
            }
            newPageIfNeeded(86f)
            sectionTitle("NOTES")
 
            val noteText = flight.notes.takeIf { it.isNotBlank() } ?: "No notes"
            val noteWords = noteText.split(" ")
            val noteLines = mutableListOf<String>()
            var currentLine = ""
 
            noteWords.forEach { word ->
                val candidate = if (currentLine.isBlank()) word else "$currentLine $word"
                if (valuePaint.measureText(candidate) > contentWidth - 24f) {
                    if (currentLine.isNotBlank()) noteLines.add(currentLine)
                    currentLine = word
                } else {
                    currentLine = candidate
                }
            }
            if (currentLine.isNotBlank()) noteLines.add(currentLine)
 
            val noteBoxHeight = maxOf(46f, noteLines.size * 16f + 22f)
 
            canvas.drawRoundRect(
                RectF(margin, y, pageWidth - margin, y + noteBoxHeight),
                8f,
                8f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = lightGrey
                }
            )
 
            noteLines.forEachIndexed { index, line ->
                canvas.drawText(
                    line,
                    margin + 12f,
                    y + 20f + (index * 16f),
                    valuePaint
                )
            }
 
            y += noteBoxHeight + 10f
 
            drawFooter()
            pdf.finishPage(page)
 
            val pdfDir = File(context.cacheDir, "shared_pdfs").apply {
                mkdirs()
            }
 
            val safeFlightNo = flight.flightNo
                .replace(Regex("[^A-Za-z0-9_-]"), "_")
 
            val file = File(
                pdfDir,
                "Ramp_Task_${safeFlightNo}_${System.currentTimeMillis()}.pdf"
            )
 
            FileOutputStream(file).use { output ->
                pdf.writeTo(output)
            }
 
            pdf.close()
 
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
 
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(
                    Intent.EXTRA_SUBJECT,
                    "Ramp Task Report - ${flight.flightNo}"
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
 
            context.startActivity(
                Intent.createChooser(
                    shareIntent,
                    "Share Flight Report as PDF"
                )
            )
        } catch (e: Exception) {
            Toast.makeText(
                context,
                "Unable to create PDF: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }
 
    fun shiftMetrics(flights: List<SavedFlight>): List<Pair<String, String>> {
        val departures = flights.filter { it.taskType.endsWith("DEPARTURE") || it.taskType.endsWith("TURNAROUND") }
        val variances = departures.mapNotNull { departureVariance(it) }
        val by = flights.mapNotNull { f -> secondsBetween(getTime(f.timings, "Chocks On"), getTime(f.timings, "BY Last Bag", "BY Last Baggage")) }
        val bt = flights.mapNotNull { f -> secondsBetween(getTime(f.timings, "Chocks On"), getTime(f.timings, "BT Last Bag", "BT Last Baggage")) }
        return listOf(
            "Total departures" to departures.size.toString(),
            "Early departures" to variances.count { it < 0 }.toString(),
            "On STD exactly" to variances.count { it == 0L }.toString(),
            "OTP (on/before STD)" to (if (variances.isEmpty()) "N/A" else String.format(Locale.US, "%.1f%%", 100.0 * variances.count { it <= 0 } / variances.size)),
            "Average delay (late only)" to (variances.filter { it > 0 }.let { if (it.isEmpty()) "N/A" else String.format(Locale.US, "%.1f min", it.average()) }),
            "ETD on/before / measured" to departures.mapNotNull { departureVariance(it, true) }.let { "${it.count { v -> v <= 0 }} / ${it.size}" },
            "Off-block on/before STD" to variances.count { it <= 0 }.toString(),
            "Off-block after STD" to variances.count { it > 0 }.toString(),
            "Departure timing unavailable" to (departures.size - variances.size).toString(),
            "Average BY last bag (${by.size})" to (if (by.isEmpty()) "—" else formatDuration(by.average().toLong())),
            "Average BT last bag (${bt.size})" to (if (bt.isEmpty()) "—" else formatDuration(bt.average().toLong())),
            "Total D-15 pieces" to flights.sumOf { f -> f.d15Entries.sumOf { it.pieces.toIntOrNull() ?: 0 } }.toString()
        )
    }

    fun flightsForShift(): List<SavedFlight> {
        val window = shiftWindowMillis() ?: return emptyList()
        val formatter = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).apply { isLenient = false }
        return loadHistory().filter { flight ->
            val savedMillis = try {
                formatter.parse(flight.date)?.time
            } catch (_: Exception) {
                null
            } ?: return@filter false
            savedMillis in window.first..window.second
        }.sortedBy { flight ->
            try { formatter.parse(flight.date)?.time ?: Long.MAX_VALUE } catch (_: Exception) { Long.MAX_VALUE }
        }
    }

    fun shareShiftReportAsPdf(flights: List<SavedFlight>) {
        if (flights.isEmpty()) {
            Toast.makeText(context, "No flights found for this shift", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val pdf = PdfDocument()
            val pageWidth = 595
            val pageHeight = 842
            val margin = 32f
            val navy = AndroidColor.rgb(11, 42, 120)
            val dark = AndroidColor.rgb(25, 31, 43)
            val grey = AndroidColor.rgb(105, 112, 124)
            val pale = AndroidColor.rgb(240, 246, 255)
            val title = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.WHITE; textSize = 20f; typeface = Typeface.DEFAULT_BOLD }
            val h = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = navy; textSize = 12f; typeface = Typeface.DEFAULT_BOLD }
            val body = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dark; textSize = 9.5f }
            val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = grey; textSize = 8f }
            var pageNo = 0
            lateinit var page: PdfDocument.Page
            lateinit var canvas: android.graphics.Canvas
            var y = 0f
            fun newPage(subtitle: String) {
                if (pageNo > 0) pdf.finishPage(page)
                pageNo++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNo).create())
                canvas = page.canvas
                canvas.drawRect(0f, 0f, pageWidth.toFloat(), 78f, Paint().apply { color = navy })
                canvas.drawText("RAMP360", margin, 31f, title)
                canvas.drawText(subtitle, margin, 53f, Paint(body).apply { color = AndroidColor.rgb(220,230,255) })
                y = 98f
            }
            fun ensure(height: Float, subtitle: String = "DAILY SHIFT REPORT • FLIGHT DETAILS") {
                if (y + height > pageHeight - 42f) newPage(subtitle)
            }
            fun line(label: String, value: String) {
                ensure(22f)
                canvas.drawText(label, margin + 8f, y + 12f, body)
                canvas.drawText(value, pageWidth - margin - 145f, y + 12f, Paint(body).apply { typeface = Typeface.DEFAULT_BOLD; color = navy })
                y += 20f
            }
            val arrivals = flights.count { it.taskType == "ARRIVAL" }
            val departures = flights.count { it.taskType == "DEPARTURE" }
            val turnarounds = flights.count { it.taskType == "TURNAROUND" }
            val freighters = flights.count { it.taskType.startsWith("FREIGHTER_") }
            val freighterArrivals = flights.count { it.taskType == "FREIGHTER_ARRIVAL" }
            val freighterDepartures = flights.count { it.taskType == "FREIGHTER_DEPARTURE" }
            val freighterTurnarounds = flights.count { it.taskType == "FREIGHTER_TURNAROUND" }
            val incomplete = flights.count { f -> getTime(f.timings, "Task Start", "Task Started").isNullOrBlank() || getTime(f.timings, "Task End").isNullOrBlank() }
            newPage("DAILY SHIFT REPORT")
            canvas.drawRoundRect(RectF(margin, y, pageWidth - margin, y + 102f), 10f, 10f, Paint().apply { color = pale })
            canvas.drawText("SHIFT OVERVIEW", margin + 12f, y + 19f, h)
            canvas.drawText("Start: $shiftStartDate $shiftStart", margin + 12f, y + 39f, body)
            canvas.drawText("End: $shiftEndDate $shiftEnd", margin + 12f, y + 57f, body)
            canvas.drawText("Total Flights: ${flights.size}", 330f, y + 39f, h)
            canvas.drawText("A $arrivals • D $departures • T $turnarounds • F $freighters ($freighterArrivals/$freighterDepartures/$freighterTurnarounds)", 330f, y + 57f, body)
            canvas.drawText("Incomplete: $incomplete", 330f, y + 75f, Paint(body).apply { color = if (incomplete == 0) AndroidColor.rgb(0,120,60) else AndroidColor.RED })
            val totalTaskSeconds = flights.mapNotNull { f -> secondsBetween(getTime(f.timings, "Task Start", "Task Started"), getTime(f.timings, "Task End")) }.sum()
            canvas.drawText("Total Task Time: ${formatDuration(totalTaskSeconds)}", margin + 12f, y + 79f, body)
            y += 120f
            shiftMetrics(flights).forEach { (label, value) -> line(label, value) }
            ensure(30f)
            canvas.drawText("FLIGHT SUMMARY", margin, y, h); y += 16f
            flights.forEachIndexed { index, f ->
                ensure(42f)
                if (index % 2 == 0) canvas.drawRect(margin, y - 4f, pageWidth - margin, y + 31f, Paint().apply { color = AndroidColor.rgb(248,250,253) })
                val flightLabel = if (f.taskType == "TURNAROUND" || f.taskType == "FREIGHTER_TURNAROUND") "${f.flightNo} / ${f.departureFlightNo}" else f.flightNo
                canvas.drawText("${index + 1}. $flightLabel", margin + 8f, y + 10f, Paint(body).apply { typeface = Typeface.DEFAULT_BOLD })
                canvas.drawText(f.taskType.replace("FREIGHTER_", "FRT "), 185f, y + 10f, small)
                canvas.drawText("${f.registration} • Stand ${f.stand}", 300f, y + 10f, body)
                val st = displayTime(getTime(f.timings, "Task Start", "Task Started")); val en = displayTime(getTime(f.timings, "Task End"))
                canvas.drawText("$st - $en", 455f, y + 10f, body)
                canvas.drawText("Duration: ${formatDuration(secondsBetween(getTime(f.timings, "Task Start", "Task Started"), getTime(f.timings, "Task End")))}", margin + 8f, y + 27f, small)
                y += 36f
            }
            flights.forEach { f ->
                ensure(120f)
                y += 12f
                val flightLabel = if (f.taskType == "TURNAROUND" || f.taskType == "FREIGHTER_TURNAROUND") "${f.flightNo} / ${f.departureFlightNo}" else f.flightNo
                canvas.drawText("$flightLabel • ${f.taskType}", margin, y, h); y += 20f
                line("A/C Regi / Type", "${f.registration} / ${f.aircraft}")
                line("Stand", f.stand)
                line("STA / STD", "${f.sta.ifBlank { "—" }} / ${f.std.ifBlank { "—" }}")
                groundReport(f).forEach { (k,v) -> line(k,v) }
                tripReport(f).forEach { (k,v) -> line(k,v) }
                if (f.taskType.endsWith("DEPARTURE") || f.taskType.endsWith("TURNAROUND")) line("Off-block vs STD", departureResult(f))
                if (f.etd.isNotBlank()) { line("Revised ETD ${f.etdDate}", f.etd); line("Off-block vs ETD", departureResult(f, true)) }
                line("Task Start / End", "${displayTime(getTime(f.timings, "Task Start", "Task Started"))} / ${displayTime(getTime(f.timings, "Task End"))}")
                y += 5f; canvas.drawText("RECORDED TIMINGS", margin, y, h); y += 16f
                (namesForTask(f.taskType) + f.timings.keys.filter { it.startsWith("Custom: ") }).distinct().filter { it != "D-15 Baggage Received" }.forEach { name -> line(name, displayTime(f.timings[name])) }
                if (f.taskType == "DEPARTURE" || f.taskType == "TURNAROUND") {
                    y += 5f; canvas.drawText("D-15 BAGS RECEIVED", margin, y, h); y += 16f
                    f.d15Entries.forEachIndexed { i, e -> line("Batch ${i + 1} • ${e.time.ifBlank { "—" }}", "${e.pieces.ifBlank { "—" }} pcs") }
                    line("Total D-15 Bags", "${f.d15Entries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs")
                    y += 5f; canvas.drawText("BAGS OFFLOAD", margin, y, h); y += 16f
                    f.offloadEntries.forEachIndexed { i, e -> line("${i + 1}. ${e.startTime.ifBlank { "—" }} → ${e.endTime.ifBlank { "—" }}", "${e.pieces.ifBlank { "—" }} pcs") }
                    line("Total Offloaded", "${f.offloadEntries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs")
                }
                ensure(42f); y += 5f; canvas.drawText("NOTES", margin, y, h); y += 18f
                f.notes.ifBlank { "No notes" }.lines().forEach { paragraph ->
                    var rest = paragraph
                    while (rest.isNotEmpty()) {
                        ensure(18f)
                        val n = body.breakText(rest, true, pageWidth - 2 * margin - 16f, null).coerceAtLeast(1)
                        canvas.drawText(rest.take(n), margin + 8f, y, body)
                        rest = rest.drop(n); y += 15f
                    }
                }
            }
            pdf.finishPage(page)
            val dir = File(context.cacheDir, "shared_pdfs").apply { mkdirs() }
            val safeStartDate = shiftStartDate.replace("/", "-")
            val safeEndDate = shiftEndDate.replace("/", "-")
            val file = File(dir, "Daily_Shift_Report_${safeStartDate}_${shiftStart.replace(":", "")}_to_${safeEndDate}_${shiftEnd.replace(":", "")}.pdf")
            FileOutputStream(file).use { pdf.writeTo(it) }
            pdf.close()
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Daily Shift Report - $shiftStartDate $shiftStart to $shiftEndDate $shiftEnd")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Daily Shift Report"))
        } catch (e: Exception) {
            Toast.makeText(context, "Unable to create shift PDF: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
 
    fun prepareEdit(flight: SavedFlight) {
        persistDraft()
        draftId = ""
        selectedFlight = flight
        selectedTaskType = flight.taskType
        flightNo = flight.flightNo
        departureFlightNo = flight.departureFlightNo
        sta = flight.sta
        std = flight.std
        etd = flight.etd
        etdDate = flight.etdDate
        eta = flight.eta; etaDate = flight.etaDate; mgt = flight.mgt; manualEtd = flight.manualEtd
        registration = flight.registration
        aircraft = flight.aircraft
        stand = flight.stand
        notes = flight.notes
        flightDate = flight.flightDate.ifBlank { flight.date.take(10) }
        departureDate = flight.departureDate.ifBlank { flightDate }
 
        stamps.clear()
        bagCounts.clear()
        bagCounts.putAll(flight.bagCounts)
        d15Entries.clear()
        d15Entries.addAll(flight.d15Entries)
        offloadEntries.clear()
        offloadEntries.addAll(flight.offloadEntries)
        stamps.addAll(
            (namesForTask(flight.taskType) + flight.timings.keys.filter { it.startsWith("Custom: ") }).distinct().map { name ->
                Stamp(
                    name = name,
                    time = flight.timings[name]?.takeIf { it.isNotBlank() }
                )
            }
        )
 
        page = AppPage.EDIT_SAVED_FLIGHT
    }
 
    @Composable
    fun SmartStampPanel() {
        var expanded by remember { mutableStateOf(false) }
        var customName by remember { mutableStateOf("") }
        var switchOpen by remember { mutableStateOf(false) }
        var voiceCandidate by remember { mutableStateOf<String?>(null) }
        var voiceDraft by remember { mutableStateOf("") }
        val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == android.app.Activity.RESULT_OK && voiceDraft == draftId) {
                val spoken = result.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
                val match = stamps.firstOrNull { it.time.isNullOrBlank() && it.name.equals(spoken, ignoreCase = true) }
                if (match != null) voiceCandidate = match.name else Toast.makeText(context, "No exact pending timing matched", Toast.LENGTH_SHORT).show()
            }
        }
        val rows = displayRowsForTask(selectedTaskType)
        val allowed = rows.filter { !it.countOnly && it.left != "BY First Bag" && it.left != "BT First Bag" }
            .flatMap { listOfNotNull(it.left, it.right) }.toSet()
        val pending = stamps.filter { it.time.isNullOrBlank() && (it.name in allowed || it.name.startsWith("Custom: ")) }
        OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text("Quick stamps • ${pending.size} pending")
        }
        if (expanded) {
            OutlinedButton(enabled = draftId.isNotBlank(), onClick = {
                voiceDraft = draftId
                val intent = Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "en-US").putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say the exact pending timing name")
                runCatching { voiceLauncher.launch(intent) }.onFailure { Toast.makeText(context, "Speech recognition unavailable", Toast.LENGTH_SHORT).show() }
            }, modifier = Modifier.fillMaxWidth()) { Text("Voice stamp (confirm before recording)") }
            voiceCandidate?.let { name ->
                AlertDialog(onDismissRequest = { voiceCandidate = null }, title = { Text("Confirm voice stamp") }, text = { Text("Record $name now? Time will be recorded at confirmation.") }, confirmButton = { TextButton(onClick = { val index = stamps.indexOfFirst { it.name == name && it.time.isNullOrBlank() }; if (index >= 0 && voiceDraft == draftId && pending.any { it.name == name }) record(index); voiceCandidate = null }) { Text("Record") } }, dismissButton = { TextButton(onClick = { voiceCandidate = null }) { Text("Cancel") } })
            }
            pending.take(6).forEach { stamp ->
                OutlinedButton(onClick = {
                    val index = stamps.indexOfFirst { it.name == stamp.name }
                    if (index >= 0) record(index)
                }, modifier = Modifier.fillMaxWidth()) { Text("Record ${stamp.name}") }
            }
            OutlinedTextField(customName, { customName = it.take(40) }, label = { Text("Custom timing name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            val label = "Custom: " + customName.trim()
            OutlinedButton(onClick = {
                if (customName.isNotBlank() && stamps.none { it.name.equals(label, ignoreCase = true) }) {
                    stamps.add(Stamp(label)); customName = ""; persistDraft()
                }
            }, enabled = customName.isNotBlank() && stamps.none { it.name.equals(label, ignoreCase = true) }) { Text("Add custom timing") }
        }
        if (draftId.isNotBlank()) {
            OutlinedButton(onClick = { persistDraft(); switchOpen = true }, modifier = Modifier.fillMaxWidth()) { Text("Switch active flight") }
        }
        if (switchOpen) {
            val other = draftPrefs.all.values.mapNotNull { runCatching { JSONObject(it as String) }.getOrNull() }
                .filter { it.optString("id") != draftId && it.optString("flight").isNotBlank() && !RampAlerts.finalized(context, it.optString("id")) }
            AlertDialog(onDismissRequest = { switchOpen = false }, title = { Text("Switch active flight") }, text = {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    if (other.isEmpty()) Text("No other active drafts")
                    other.forEach { obj ->
                        OutlinedButton(onClick = { switchOpen = false; resumeDraft(obj) }, modifier = Modifier.fillMaxWidth()) {
                            Text(obj.optString("flight") + " • " + obj.optString("stand"))
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { switchOpen = false }) { Text("Close") } })
        }
    }

    @Composable
    fun LiveControls() {
        val times = stamps.associate { it.name to (it.time ?: "") }
        val depDate = if (selectedTaskType.endsWith("TURNAROUND")) departureDate else flightDate
        if (!selectedTaskType.endsWith("DEPARTURE")) {
            OutlinedTextField(eta, { eta = it }, label = { Text("ETA (HH:mm)") }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { showFlightDatePicker(etaDate.ifBlank { flightDate }) { etaDate = it } }) { Text("ETA date: ${etaDate.ifBlank { flightDate }}") }
        }
        if (selectedTaskType.endsWith("TURNAROUND")) {
            OutlinedTextField(mgt, { if (it.all(Char::isDigit) && it.length <= 4) mgt = it }, label = { Text("Minimum Ground Time (minutes)") }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(manualEtd, { manualEtd = it }); Text(if (manualEtd) "Manual ETD" else "Automatic ETD") }
        }
        if (!selectedTaskType.endsWith("ARRIVAL") && (!selectedTaskType.endsWith("TURNAROUND") || manualEtd)) {
            OutlinedTextField(etd, { etd = it }, label = { Text("Revised ETD (HH:mm)") }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { showFlightDatePicker(etdDate.ifBlank { depDate }) { etdDate = it } }) { Text("ETD date: ${etdDate.ifBlank { depDate }}") }
        }
        if (!selectedTaskType.endsWith("ARRIVAL") && draftId.isNotBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(alerts, { alerts = it; persistDraft() }); Text("Departure notifications") }
        }
        LiveSummary(selectedTaskType, sta, std, flightDate, depDate, eta, etaDate, etd, etdDate, mgt, manualEtd, times, false)
    }

    fun checkMissingAndSave(isUpdate: Boolean) {
        val missing = stamps
            .filter { it.name != "D-15 Baggage Received" && it.time.isNullOrBlank() }
            .map { it.name }
 
        val d15CountMissing =
            namesForTask(selectedTaskType).contains("D-15 Baggage Received") &&
                d15Entries.none { it.pieces.isNotBlank() }
 
        if (missing.isEmpty() && !d15CountMissing) {
            if (isUpdate) updateSavedFlight() else saveNewFlight()
        } else {
            missingTimings = if (d15CountMissing) {
                missing + "D-15 Baggage Count"
            } else {
                missing
            }
            showMissingWarning = true
        }
    }
 
    fun goHome() {
        persistDraft()
        draftId = ""
        draftRefresh++
        selectedFlight = null
        selectedTaskType = ""
        resetForm()
        page = AppPage.HOME
    }
 
    fun goHistory() {
        persistDraft()
        draftId = ""
        draftRefresh++
        selectedFlight = null
        historySearch = ""
        page = AppPage.HISTORY
    }
 
    BackHandler(enabled = page != AppPage.HOME) {
        when (page) {
            AppPage.HISTORY_DETAILS -> page = AppPage.HISTORY
            AppPage.EDIT_SAVED_FLIGHT -> page = AppPage.HISTORY_DETAILS
            AppPage.ACTIVE_FLIGHT -> { persistDraft(); page = AppPage.FLIGHT_SETUP }
            AppPage.FLIGHT_SETUP -> goHome()
            AppPage.HISTORY -> goHome()
            AppPage.SHIFT_REPORT, AppPage.TOOLS, AppPage.SETTINGS -> goHome()
            AppPage.HOME -> Unit
        }
    }
 
    if (timelineOpen) {
        val source = if (page == AppPage.HISTORY_DETAILS) selectedFlight?.timings.orEmpty() else stamps.associate { it.name to (it.time ?: "") }
        val anchor = clockMinutes(source["Task Start"]) ?: clockMinutes(source["On Block"])
        val entries = source.entries.filter { clockMinutes(it.value) != null }.sortedBy { val m = clockMinutes(it.value) ?: 0; if (anchor == null) m else (m - anchor + 1440) % 1440 }
        AlertDialog(onDismissRequest = { timelineOpen = false }, title = { Text("Flight timeline") }, text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item { Text("Clock times only; midnight order estimated from Task Start / On Block.") }
                items(entries) { entry -> Text("${entry.value}  •  ${entry.key}", modifier = Modifier.padding(vertical = 5.dp)) }
                if (entries.isEmpty()) item { Text("No recorded timings") }
            }
        }, confirmButton = { TextButton(onClick = { timelineOpen = false }) { Text("Close") } })
    }
    if (duplicateWarning) {
        AlertDialog(onDismissRequest = { duplicateWarning = false }, title = { Text("Possible duplicate flight") }, text = { Text("A flight with the same number, date and operation already exists. Continue only if this is a separate task.") }, confirmButton = { TextButton(onClick = { duplicateWarning = false; if (stamps.isEmpty()) initializeStampsForTask(selectedTaskType); page = AppPage.ACTIVE_FLIGHT; persistDraft() }) { Text("Continue") } }, dismissButton = { TextButton(onClick = { duplicateWarning = false }) { Text("Review") } })
    }
    if (showMissingWarning) {
        AlertDialog(
            onDismissRequest = {
                showMissingWarning = false
            },
            title = {
                Text("Some timings are missing")
            },
            text = {
                Text(
                    "Missing: ${
                        missingTimings.joinToString(", ")
                    }\n\nSave anyway?"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showMissingWarning = false
                        if (page == AppPage.EDIT_SAVED_FLIGHT) {
                            updateSavedFlight()
                        } else {
                            saveNewFlight()
                        }
                    }
                ) {
                    Text("SAVE ANYWAY")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showMissingWarning = false
                    }
                ) {
                    Text("CANCEL")
                }
            }
        )
    }
 
    flightToDelete?.let { flight ->
        AlertDialog(
            onDismissRequest = {
                flightToDelete = null
            },
            title = {
                Text("Delete Flight?")
            },
            text = {
                Text(
                    "Delete ${flight.flightNo} from history? This cannot be undone."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteFlight(flight)
                    }
                ) {
                    Text("DELETE")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        flightToDelete = null
                    }
                ) {
                    Text("CANCEL")
                }
            }
        )
    }
 
    if (backupAction.isNotEmpty()) {
        AlertDialog(onDismissRequest = { backupAction = ""; backupPassword = ""; encryptedInput = null },
            title = { Text(if (backupAction == "decrypt") "Unlock encrypted backup" else "Encrypt backup") },
            text = { Column { Text("Keep this password safe. It cannot be recovered."); OutlinedTextField(value = backupPassword, onValueChange = { backupPassword = it }, label = { Text("Password (8+ characters)") }, singleLine = true, visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()) } },
            confirmButton = { TextButton(enabled = backupPassword.length >= 8, onClick = {
                if (backupAction == "decrypt") {
                    pendingBackup = runCatching { JSONObject(rampDecrypt(encryptedInput ?: error("Missing backup"), backupPassword)).also { b -> require(b.getString("format") == "ramp-backup-v1"); val h = b.getJSONArray("history"); for (i in 0 until h.length()) { val f = h.getJSONObject(i); require(f.has("flightNo") && f.has("timings")) }; val d = b.getJSONObject("drafts"); d.keys().forEach { k -> require(d.getJSONObject(k).getString("id") == k && d.getJSONObject(k).has("type")) } } }.getOrNull()
                    if (pendingBackup == null) Toast.makeText(context, "Wrong password or damaged backup", Toast.LENGTH_LONG).show()
                    encryptedInput = null; backupPassword = ""
                } else { encryptedExport = true; exportBackup.launch("Ramp360-encrypted.json") }
                backupAction = ""
            }) { Text("CONTINUE") } }, dismissButton = { TextButton(onClick = { backupAction = ""; backupPassword = ""; encryptedInput = null }) { Text("CANCEL") } })
    }
    pendingBackup?.let { backup ->
        AlertDialog(onDismissRequest = { pendingBackup = null }, title = { Text("Restore backup?") },
            text = { Text("Backup contains ${backup.getJSONArray("history").length()} saved flights, ${backup.getJSONObject("drafts").length()} active drafts, ${backup.optJSONArray("tools")?.length() ?: 0} tool records and ${backup.optJSONArray("recovery")?.length() ?: 0} recovery records. Merge keeps current records and adds missing records. Replace removes current records. Export a backup first.") },
            confirmButton = { Row { TextButton(onClick = {
                val result = runCatching {
                    val historyPrefs = context.getSharedPreferences("ramp_history", 0)
                    val history = rampMergeRecords(JSONArray(historyPrefs.getString("flights", "[]") ?: "[]"), backup.getJSONArray("history"), "draftId")
                    val toolsPrefs = context.getSharedPreferences("ramp_tools_v22", 0)
                    val recoveryPrefs = context.getSharedPreferences("ramp_recovery", 0)
                    val tools = rampMergeRecords(JSONArray(toolsPrefs.getString("records", "[]") ?: "[]"), backup.optJSONArray("tools") ?: JSONArray(), "id")
                    val recovery = rampMergeRecords(JSONArray(recoveryPrefs.getString("records", "[]") ?: "[]"), backup.optJSONArray("recovery") ?: JSONArray(), "id")
                    val drafts = backup.getJSONObject("drafts")
                    val editor = draftPrefs.edit()
                    drafts.keys().forEach { k -> if (!draftPrefs.contains(k)) editor.putString(k, drafts.getJSONObject(k).toString()) }
                    check(historyPrefs.edit().putString("flights", history.toString()).commit())
                    check(editor.commit())
                    check(toolsPrefs.edit().putString("records", tools.toString()).commit())
                    check(recoveryPrefs.edit().putString("records", recovery.toString()).commit())
                    rampRestoreExtras(context, backup, true)
                    templates = templatePrefs.getString("items", "[]") ?: "[]"
                }
                RampAlerts.sync(context); draftRefresh++; historyRefreshKey++; pendingBackup = null
                Toast.makeText(context, if (result.isSuccess) "Backup merged; existing records kept" else "Merge incomplete; check records", Toast.LENGTH_LONG).show()
            }) { Text("MERGE") }; TextButton(onClick = {
                draftId = ""
                val d = backup.getJSONObject("drafts")
                val editor = draftPrefs.edit().clear()
                d.keys().forEach { k -> editor.putString(k, d.getJSONObject(k).toString()) }
                val ok = context.getSharedPreferences("ramp_history", 0).edit().putString("flights", backup.getJSONArray("history").toString()).commit()
                val draftsOk = editor.commit()
                val recoveryOk = backup.optJSONArray("recovery")?.let { context.getSharedPreferences("ramp_recovery", 0).edit().putString("records", it.toString()).commit() } ?: true
                val toolsOk = backup.optJSONArray("tools")?.let { context.getSharedPreferences("ramp_tools_v22", 0).edit().putString("records", it.toString()).commit() } ?: true
                val extrasOk = runCatching { rampRestoreExtras(context, backup, false) }.isSuccess
                templates = templatePrefs.getString("items", "[]") ?: "[]"
                RampAlerts.sync(context)
                resetForm(); selectedTaskType = ""; selectedFlight = null; draftRefresh++; historyRefreshKey++; pendingBackup = null
                Toast.makeText(context, if (ok && draftsOk && toolsOk && recoveryOk && extrasOk) "Backup restored" else "Restore incomplete; retry backup", Toast.LENGTH_LONG).show()
            }) { Text("REPLACE & RESTORE") } } }, dismissButton = { TextButton(onClick = { pendingBackup = null }) { Text("CANCEL") } })
    }
    val accentColor = when (accent) { "Teal" -> Color(0xFF00695C); "Purple" -> Color(0xFF6941A5); "Emerald" -> Color(0xFF087A2F); else -> RoyalBlue }
    // Dark appearance is restricted to the new navigation and dashboard screens.
    val darkDashboard = appearance == "Dark" && page in listOf(AppPage.HOME, AppPage.TOOLS, AppPage.SETTINGS)
    val scheme = if (darkDashboard) darkColorScheme(primary = Color(0xFF9FC5FF)) else lightColorScheme(primary = if (appearance == "Sunlight") Color.Black else accentColor, background = Color.White, surface = Color.White)
    val density = androidx.compose.ui.platform.LocalDensity.current
    CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(density.density, density.fontScale * textScale)) {
    MaterialTheme(colorScheme = scheme) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 8.dp
                ) {
                    NavigationBarItem(
                        selected = page in listOf(
                            AppPage.HOME,
                            AppPage.FLIGHT_SETUP,
                            AppPage.ACTIVE_FLIGHT
                        ),
                        onClick = { goHome() },
                        icon = { Text("⌂") },
                        label = { Text("Home") }
                    )
 
                    NavigationBarItem(
                        selected = page in listOf(
                            AppPage.HISTORY,
                            AppPage.HISTORY_DETAILS,
                            AppPage.EDIT_SAVED_FLIGHT
                        ),
                        onClick = { goHistory() },
                        icon = { Text("◷") },
                        label = { Text("History") }
                    )
 
                    NavigationBarItem(
                        selected = page == AppPage.SHIFT_REPORT,
                        onClick = { goHome(); page = AppPage.SHIFT_REPORT },
                        icon = { Text("▤") },
                        label = { Text("Reports") }
                    )
                    NavigationBarItem(selected = page == AppPage.TOOLS, onClick = { goHome(); page = AppPage.TOOLS }, icon = { Text("⚙") }, label = { Text("Tools") })
                    NavigationBarItem(selected = page == AppPage.SETTINGS, onClick = { goHome(); page = AppPage.SETTINGS }, icon = { Text("☰") }, label = { Text("Settings") })
                }
            }
        ) { outerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(outerPadding)
            ) {
                when (page) {
                    AppPage.TOOLS -> {
                        LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            item { Text("Tools", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
                            item { RampSmartTools() }
                            item { RampRecovery { historyRefreshKey++ } }
                            item { RampEditHistory() }
                            item { RampLocalBackup() }
                            item { Text("Backup & recovery", fontWeight = FontWeight.Bold); Text("Last successful export: $lastBackup") }
                            item { OutlinedButton(onClick = { encryptedExport = false; backupPassword = ""; exportBackup.launch("Ramp360-backup.json") }, modifier = Modifier.fillMaxWidth()) { Text("Backup") } }
                            item { OutlinedButton(onClick = { backupPassword = ""; backupAction = "encrypt" }, modifier = Modifier.fillMaxWidth()) { Text("Encrypted backup") } }
                            item { OutlinedButton(onClick = { importBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }, modifier = Modifier.fillMaxWidth()) { Text("Restore") } }
                        }
                    }
                    AppPage.SETTINGS -> {
                        LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            item { Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold) }
                            item { Text("My profile", fontWeight = FontWeight.Bold); OutlinedTextField(value = profileName, onValueChange = { profileName = it; uiPrefs.edit().putString("profileName", it).apply() }, label = { Text("Display name") }, singleLine = true, modifier = Modifier.fillMaxWidth()); OutlinedTextField(value = profileRole, onValueChange = { profileRole = it; uiPrefs.edit().putString("profileRole", it).apply() }, label = { Text("Designation") }, singleLine = true, modifier = Modifier.fillMaxWidth()) }
                            item { Text("Appearance", fontWeight = FontWeight.Bold); Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("Light", "Dark", "Sunlight").forEach { option -> FilterChip(selected = appearance == option, onClick = { appearance = option; uiPrefs.edit().putString("appearance", option).apply() }, label = { Text(option) }) } }; Text("Dark applies to Home, Tools and Settings only.") }
                            item { Text("Accent colour"); Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("Blue", "Teal", "Purple").forEach { option -> FilterChip(selected = accent == option, onClick = { accent = option; uiPrefs.edit().putString("accent", option).apply() }, label = { Text(option) }) } } }
                            item { FilterChip(selected = accent == "Emerald", onClick = { accent = "Emerald"; uiPrefs.edit().putString("accent", accent).apply() }, label = { Text("Emerald green") }) }
                            item { Text("Home layout", fontWeight = FontWeight.Bold) }
                            item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Single-column operation buttons", Modifier.weight(1f)); Switch(checked = singleColumn, onCheckedChange = { singleColumn = it; uiPrefs.edit().putBoolean("singleColumn", it).apply() }) } }
                            item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Compact home spacing", Modifier.weight(1f)); Switch(checked = compactHome, onCheckedChange = { compactHome = it; uiPrefs.edit().putBoolean("compactHome", it).apply() }) } }
                            item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Show UAE clock", Modifier.weight(1f)); Switch(checked = showHomeClock, onCheckedChange = { showHomeClock = it; uiPrefs.edit().putBoolean("showHomeClock", it).apply() }) } }
                            item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Show profile on home", Modifier.weight(1f)); Switch(checked = showHomeProfile, onCheckedChange = { showHomeProfile = it; uiPrefs.edit().putBoolean("showHomeProfile", it).apply() }) } }
                            item { Text("Font size: ${(textScale * 100).toInt()}%"); Slider(value = textScale, onValueChange = { textScale = it }, onValueChangeFinished = { uiPrefs.edit().putFloat("scale", textScale).apply() }, valueRange = 0.9f..1.2f, steps = 2) }
                            item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Stamp haptic feedback", Modifier.weight(1f)); Switch(checked = haptic, onCheckedChange = { haptic = it; uiPrefs.edit().putBoolean("haptic", it).apply() }) } }
                            item { Row(verticalAlignment = Alignment.CenterVertically) { Text("Keep screen on during active flight", Modifier.weight(1f)); Switch(checked = keepScreen, onCheckedChange = { keepScreen = it; uiPrefs.edit().putBoolean("keepScreen", it).apply() }) } }
                            item { Text("Security", fontWeight = FontWeight.Bold); Row(verticalAlignment = Alignment.CenterVertically) { Text("Require biometrics or device screen lock on app launch", Modifier.weight(1f)); Switch(checked = deviceLock, onCheckedChange = { enabled ->
                                if (enabled && !context.getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure) Toast.makeText(context, "Set a device PIN, pattern or password first", Toast.LENGTH_LONG).show()
                                else { deviceLock = enabled; uiPrefs.edit().putBoolean("deviceLock", enabled).apply() }
                            }) }; Text("Applies on a fresh app launch; does not lock when switching apps.", style = MaterialTheme.typography.bodySmall) }
                            item { Text("Operational settings", fontWeight = FontWeight.Bold) }
                            item { DepartureAlertSettings() }
                            item { BaggageKpiSettings() }
                            item { Text("About Ramp360", fontWeight = FontWeight.Bold); Text("Version 3.0 • Release candidate"); Text("Developed by Abid Peediyakkal") }
                        }
                    }
                    AppPage.HOME -> {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(if (darkDashboard) MaterialTheme.colorScheme.background else if (appearance == "Sunlight") Color.White else SoftBlue)
                                .padding(horizontal = 14.dp),
                            contentPadding = PaddingValues(
                                top = 12.dp,
                                bottom = 16.dp
                            ),
                            verticalArrangement = Arrangement.spacedBy(if (compactHome) 5.dp else 10.dp)
                        ) {
                            item {
                                var now by remember { mutableStateOf(System.currentTimeMillis()) }
                                LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
                                Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Navy, accentColor)), RoundedCornerShape(18.dp)).padding(12.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { androidx.compose.foundation.Image(painter = androidx.compose.ui.res.painterResource(R.drawable.ramp360_icon), contentDescription = "Ramp360 logo", modifier = Modifier.size(44.dp)); Text("Ramp360", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = Color.White) }
                                    Text("Smart Ramp Operations", color = Color.White)
                                    if (showHomeProfile) { Text(profileName.ifBlank { "Ramp360 User" }, color = Color.White); if (profileRole.isNotBlank()) Text(profileRole, color = Color.White, style = MaterialTheme.typography.labelSmall) }
                                    Spacer(Modifier.height(2.dp))
                                    if (showHomeClock) Text(uaeFormat(now, "HH:mm:ss") + "  UAE", color = Color.White, style = MaterialTheme.typography.titleLarge)
                                }
                            }
                            item {
                                Text("Select your operation", fontWeight = FontWeight.Bold)
                                if (singleColumn) {
                                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OperationCard("ARRIVAL", "Arrival timings", "↘ ✈") { startNewTask("ARRIVAL") }
                                        OperationCard("DEPARTURE", "Departure timings", "✈ ↗") { startNewTask("DEPARTURE") }
                                        OperationCard("TURNAROUND", "Full turnaround", "✈ ↻") { startNewTask("TURNAROUND") }
                                        OperationCard("FREIGHTER", "Cargo handling", "✈ ▣") { startNewTask("FREIGHTER_ARRIVAL") }
                                    }
                                } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.weight(1f)) { OperationCard("ARRIVAL", "Arrival timings", "↘ ✈") { startNewTask("ARRIVAL") } }
                                    Box(Modifier.weight(1f)) { OperationCard("DEPARTURE", "Departure timings", "✈ ↗") { startNewTask("DEPARTURE") } }
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.weight(1f)) { OperationCard("TURNAROUND", "Full turnaround", "✈ ↻") { startNewTask("TURNAROUND") } }
                                    Box(Modifier.weight(1f)) { OperationCard("FREIGHTER", "Cargo handling", "✈ ▣") { startNewTask("FREIGHTER_ARRIVAL") } }
                                }
                                }
                            }
                            item {
                                val drafts = remember(draftRefresh, page) { draftPrefs.all.values.mapNotNull { runCatching { JSONObject(it as String) }.getOrNull() }.filter { it.optString("flight").isNotBlank() && !RampAlerts.finalized(context, it.optString("id")) } }
                                val saved = remember(historyRefreshKey, page) { loadHistory().filter { it.flightNo.isNotBlank() && !validClock(it.timings["Task End"]) } }
                                val completed = loadHistory().count { it.date.take(10) == todayText && validClock(it.timings["Task End"]) }
                                Text("Active: ${drafts.size + saved.size}  •  Completed today: $completed", fontWeight = FontWeight.Bold)
                                if (drafts.size == 1) OutlinedButton(onClick = { resumeDraft(drafts.first()) }, modifier = Modifier.fillMaxWidth()) { Text("Quick resume • ${drafts.first().optString("flight")}") }
                                Text("Live Flight Dashboard (${drafts.size + saved.size})", fontWeight = FontWeight.Bold)
                                if (drafts.isEmpty() && saved.isEmpty()) Text("No Active Flights")
                                drafts.forEach { obj ->
                                    key(obj.optString("id")) {
                                        val type = obj.optString("type")
                                        val times = obj.optJSONArray("stamps") ?: JSONArray()
                                        val map = (0 until times.length()).mapNotNull { times.optJSONObject(it) }.associate { it.optString("name") to it.optString("time") }
                                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { resumeDraft(obj) }) {
                                            Column(Modifier.padding(12.dp)) {
                                                Text("${obj.optString("flight")} ${obj.optString("departure")} • Stand ${obj.optString("stand")}", fontWeight = FontWeight.Bold)
                                                RampRecordProgress(namesForTask(type), map)
                                                LiveSummary(type, obj.optString("sta"), obj.optString("std"), obj.optString("date"), if (type.endsWith("TURNAROUND")) obj.optString("departureDate") else obj.optString("date"), obj.optString("eta"), obj.optString("etaDate"), obj.optString("etd"), obj.optString("etdDate"), obj.optString("mgt"), obj.optBoolean("manualEtd", obj.optString("etd").isNotBlank()), map)
                                                var cancelDraft by remember { mutableStateOf(false) }
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    OutlinedButton(onClick = { resumeDraft(obj) }, modifier = Modifier.weight(1f)) { Text("OPEN FLIGHT") }
                                                    TextButton(onClick = { cancelDraft = true }) { Text("Cancel") }
                                                }
                                                if (cancelDraft) AlertDialog(onDismissRequest = { cancelDraft = false }, title = { Text("Cancel active flight?") }, text = { Text("This removes this unsaved draft and its alerts. Export a backup first if needed.") }, confirmButton = { TextButton(onClick = { if (draftPrefs.edit().remove(obj.optString("id")).commit()) { RampAlerts.sync(context); draftRefresh++ } else Toast.makeText(context, "Cancel failed", Toast.LENGTH_SHORT).show(); cancelDraft = false }) { Text("Remove draft") } }, dismissButton = { TextButton(onClick = { cancelDraft = false }) { Text("Keep flight") } })
                                            }
                                        }
                                    }
                                }
                                saved.forEach { f ->
                                    key("saved-${f.storageIndex}") {
                                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { prepareEdit(f) }) {
                                            Column(Modifier.padding(12.dp)) {
                                                Text("${f.flightNo} ${f.departureFlightNo} • Stand ${f.stand}", fontWeight = FontWeight.Bold)
                                                RampRecordProgress(namesForTask(f.taskType), f.timings)
                                                SavedLiveSummary(f)
                                                OutlinedButton(onClick = { prepareEdit(f) }, modifier = Modifier.fillMaxWidth()) { Text("OPEN FLIGHT") }
                                            }
                                        }
                                    }
                                }

                            }
                        }
                    }
 
                    AppPage.FLIGHT_SETUP -> {
                        FlightSetupScreen(
                            taskType = selectedTaskType,
                            flightNo = flightNo,
                            departureFlightNo = departureFlightNo,
                            sta = sta,
                            std = std,
                            registration = registration,
                            aircraft = aircraft,
                            stand = stand,
                            flightDate = flightDate,
                            departureDate = departureDate,
                            onFlightNoChange = { flightNo = it.uppercase(Locale.ROOT) },
                            onDepartureFlightNoChange = { departureFlightNo = it.uppercase(Locale.ROOT) },
                            onStaChange = { sta = it },
                            onStdChange = { std = it },
                            onRegistrationChange = { registration = it.uppercase(Locale.ROOT) },
                            onAircraftChange = { aircraft = it.uppercase(Locale.ROOT) },
                            onStandChange = { stand = it.uppercase(Locale.ROOT) },
                            onFlightDateClick = { showFlightDatePicker(flightDate) { flightDate = it } },
                            onDepartureDateClick = { showFlightDatePicker(departureDate) { departureDate = it } },
                            onTaskTypeChange = { selectedTaskType = it },
                            templatePanel = {
                                var open by remember { mutableStateOf(false) }
                                val list = runCatching { JSONArray(templates) }.getOrElse { JSONArray() }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { open = true }) { Text("Favourites") }
                                    OutlinedButton(enabled = flightNo.isNotBlank(), onClick = {
                                        val item = JSONObject().put("type", selectedTaskType).put("flight", flightNo).put("departure", departureFlightNo).put("sta", sta).put("std", std).put("aircraft", aircraft).put("stand", stand)
                                        val updated = JSONArray()
                                        for (i in 0 until list.length()) { val old = list.optJSONObject(i) ?: continue; if (old.optString("type") != selectedTaskType || old.optString("flight") != flightNo) updated.put(old) }
                                        updated.put(item); templates = updated.toString(); templatePrefs.edit().putString("items", templates).apply()
                                        Toast.makeText(context, "Favourite saved", Toast.LENGTH_SHORT).show()
                                    }) { Text("Save template") }
                                }
                                if (open) AlertDialog(onDismissRequest = { open = false }, title = { Text("Flight favourites") }, text = {
                                    Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                                        val matching = (0 until list.length()).mapNotNull { list.optJSONObject(it) }.filter { it.optString("type") == selectedTaskType }
                                        if (matching.isEmpty()) Text("No templates for this flight type")
                                        matching.forEach { item ->
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                TextButton(modifier = Modifier.weight(1f), enabled = stamps.none { !it.time.isNullOrBlank() } && bagCounts.isEmpty() && d15Entries.isEmpty() && offloadEntries.isEmpty(), onClick = {
                                                    flightNo = item.optString("flight"); departureFlightNo = item.optString("departure"); sta = item.optString("sta"); std = item.optString("std"); aircraft = item.optString("aircraft"); stand = item.optString("stand"); registration = ""; open = false
                                                }) { Text(item.optString("flight") + " • " + item.optString("stand")) }
                                                TextButton(onClick = { val updated = JSONArray(); for (i in 0 until list.length()) { val old = list.optJSONObject(i) ?: continue; if (old.toString() != item.toString()) updated.put(old) }; templates = updated.toString(); templatePrefs.edit().putString("items", templates).apply() }) { Text("Remove") }
                                            }
                                        }
                                        Text("Check schedule and stand before starting. Registration and actual timings are not copied.")
                                    }
                                }, confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } })
                            },
                            onBack = { goHome() },
                            onStart = {
                                if ((sta.isNotBlank() && !validClock(sta)) || (std.isNotBlank() && !validClock(std))) { Toast.makeText(context, "Enter valid STA / STD (HH:mm)", Toast.LENGTH_LONG).show() } else {
                                val duplicate = loadHistory().any { it.flightNo.equals(flightNo, true) && it.flightDate == flightDate && it.taskType == selectedTaskType } || draftPrefs.all.values.any { raw -> runCatching { val d = JSONObject(raw as String); d.optString("id") != draftId && d.optString("flight").equals(flightNo, true) && d.optString("date") == flightDate && d.optString("type") == selectedTaskType }.getOrDefault(false) }
                                if (duplicate) duplicateWarning = true else {
                                    if (stamps.isEmpty()) initializeStampsForTask(selectedTaskType)
                                    page = AppPage.ACTIVE_FLIGHT
                                    persistDraft()
                                }
                                }
                            }
                        )
                    }
 
                    AppPage.ACTIVE_FLIGHT -> {
                        Scaffold(
                            topBar = {
                                val activeTheme = when (selectedTaskType) {
                                    "ARRIVAL" -> Color(0xFF087A2F)
                                    "DEPARTURE" -> Color(0xFF1754BD)
                                    "FREIGHTER_ARRIVAL", "FREIGHTER_DEPARTURE", "FREIGHTER_TURNAROUND" -> Color(0xFF7541B5)
                                    else -> Color(0xFFD31313)
                                }
 
                                TopAppBar(
                                    colors = TopAppBarDefaults.topAppBarColors(
                                        containerColor = activeTheme,
                                        titleContentColor = Color.White,
                                        navigationIconContentColor = Color.White
                                    ),
                                    title = {
                                        Column {
                                            Text(selectedTaskType.replace("_", " • "))
                                            Text(
                                                "$flightNo • Stand $stand",
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                    },
                                    navigationIcon = {
                                        IconButton(
                                            onClick = {
                                                persistDraft()
                                                page = AppPage.FLIGHT_SETUP
                                            }
                                        ) {
                                            Icon(
                                                Icons.Default.ArrowBack,
                                                contentDescription = "Back"
                                            )
                                        }
                                    }
                                )
                            }
                        ) { padding ->
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(padding)
                                    .padding(horizontal = 14.dp),
                                contentPadding = PaddingValues(
                                    top = 10.dp,
                                    bottom = 24.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                            item(key = "live-controls") { LiveControls(); SmartStampPanel() }
                            item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { timelineOpen = true }, modifier = Modifier.weight(1f)) { Text("Timeline") }
                                OutlinedButton(onClick = { undoLastRecord() }, enabled = undoStamp?.first == draftId, modifier = Modifier.weight(1f)) { Text("Undo stamp") }
                            } }
                            items(
                                displayRowsForTask(selectedTaskType) + stamps.filter { it.name.startsWith("Custom: ") }.map { TaskDisplayRow(it.name) },
                                key = { "active-${it.left}-${it.right ?: ""}" }
                            ) { row ->
                                val leftIndex = stamps.indexOfFirst { it.name == row.left }
                                val rightIndex = row.right?.let { rightName ->
                                    stamps.indexOfFirst { it.name == rightName }
                                } ?: -1
 
                                if (row.left == "BY First Bag" || row.left == "BT First Bag") {
                                    val kind = row.left.substringBefore(" ")
                                    BaggageTripCard(kind, readTrips(bagCounts, kind), stamps.firstOrNull { it.name == "Chocks On" }?.time,
                                        status = bagCounts["status_$kind"] ?: "Open",
                                        onStatus = { status -> bagCounts["status_$kind"] = status; if (status == "N/A") bagCounts["trip_$kind"] = "[]"; syncTripStamps(); persistDraft() },
                                        onChange = { trips ->
                                            bagCounts["trip_$kind"] = encodeTrips(trips)
                                            syncTripStamps()
                                            persistDraft()
                                        })
                                } else if (row.left == "D-15 Baggage Received") {
                                    D15BagsCard(
                                        entries = d15Entries,
                                        onAdd = { d15Entries.add(D15Entry("", currentTime())) },
                                        onPiecesChange = { index, value ->
                                            if (value.all { it.isDigit() }) d15Entries[index] = d15Entries[index].copy(pieces = value)
                                        },
                                        onTimeChange = { index, value -> d15Entries[index] = d15Entries[index].copy(time = value) },
                                        onDelete = { index -> d15Entries.removeAt(index) }
                                    )
                                } else {
                                    TaskTimingRow(
                                        row = row,
                                        leftStamp = stamps.getOrNull(leftIndex),
                                        rightStamp = stamps.getOrNull(rightIndex),
                                        leftBagCount = bagCounts[row.left] ?: "",
                                        onLeftBagCountChange = { value -> if (value.all { it.isDigit() }) bagCounts[row.left] = value },
                                        onLeftRecord = { if (leftIndex >= 0) record(leftIndex) },
                                        onLeftEdit = { if (leftIndex >= 0) editStamp(leftIndex) },
                                        onLeftReset = { if (leftIndex >= 0) resetStamp(leftIndex) },
                                        onRightRecord = { if (rightIndex >= 0) record(rightIndex) },
                                        onRightEdit = { if (rightIndex >= 0) editStamp(rightIndex) },
                                        onRightReset = { if (rightIndex >= 0) resetStamp(rightIndex) },
                                        taskType = selectedTaskType
                                    )
                                }
 
                                if (row.left == "Last Bag Received" && (selectedTaskType == "DEPARTURE" || selectedTaskType == "TURNAROUND")) {
                                    Spacer(Modifier.height(9.dp))
                                    BagsOffloadCard(
                                        entries = offloadEntries,
                                        onAdd = { offloadEntries.add(OffloadEntry(startTime = currentTime())) },
                                        onChange = { index, entry -> offloadEntries[index] = entry },
                                        onDelete = { index -> offloadEntries.removeAt(index) }
                                    )
                                }
                            }
 
                                item {
                                    val timingMap = stamps.associate {
                                        it.name to (it.time ?: "")
                                    }
 
                                    val taskStart = getTime(timingMap, "Task Start", "Task Started")
                                    val taskEnd = getTime(timingMap, "Task End")
                                    val chocksOn = getTime(timingMap, "Chocks On")
                                    val onBlock = getTime(timingMap, "On Block")
                                    val offBlock = getTime(timingMap, "Off Block")
                                    val byFirst = getTime(timingMap, "BY First Bag")
                                    val byLast = getTime(timingMap, "BY Last Bag")
                                    val btFirst = getTime(timingMap, "BT First Bag")
                                    val btLast = getTime(timingMap, "BT Last Bag")
 
                                    SummaryCard(
                                        taskType = selectedTaskType,
                                        taskDuration = formatDuration(secondsBetween(taskStart, taskEnd)),
                                        turnaround = formatDuration(
                                            secondsBetween(
                                                onBlock,
                                                if (selectedTaskType == "FREIGHTER_TURNAROUND") getTime(timingMap, "Chocks Off") else offBlock
                                            )
                                        ),
                                        localFirst = formatDuration(
                                            secondsBetween(chocksOn, byFirst)
                                        ),
                                        localLast = formatDuration(
                                            secondsBetween(chocksOn, byLast)
                                        ),
                                        transferFirst = formatDuration(
                                            secondsBetween(chocksOn, btFirst)
                                        ),
                                        transferLast = formatDuration(
                                            secondsBetween(chocksOn, btLast)
                                        )
                                    )
                                }
 
                                item {
                                    if (selectedTaskType.isNotBlank()) {
                                        DelayRemarksPanel { reason, minutes, detail ->
                                            val line = "Delay: $reason | ${minutes.ifBlank { "Not recorded" }} min | $detail"
                                            notes = listOf(notes, line).filter { it.isNotBlank() }.joinToString("\n")
                                        }
                                    }
                                }
                                item {
                                    OutlinedTextField(
                                        value = notes,
                                        onValueChange = {
                                            notes = it
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp),
                                        label = {
                                            Text("Notes")
                                        }
                                    )
                                }
 
                                item {
                                    Button(
                                        onClick = {
                                            checkMissingAndSave(isUpdate = false)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(54.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Navy
                                        )
                                    ) {
                                        Text("SAVE FLIGHT")
                                    }
                                }
                            }
                        }
                    }
 
                    AppPage.HISTORY -> {
                        val history = remember(historyRefreshKey) {
                            loadHistory()
                        }
 
                        val filteredHistory =
                            if (historySearch.isBlank()) {
                                history
                            } else {
                                val query = historySearch.trim().lowercase()
 
                                history.filter { flight ->
                                    flight.flightNo.lowercase().contains(query) ||
                                        flight.departureFlightNo.lowercase().contains(query) ||
                                        flight.registration.lowercase().contains(query) ||
                                        flight.aircraft.lowercase().contains(query) ||
                                        flight.stand.lowercase().contains(query) ||
                                        flight.date.lowercase().contains(query) ||
                                        flight.taskType.lowercase().contains(query)
                                }
                            }
 
                        Scaffold(
                            topBar = {
                                TopAppBar(
                                    title = {
                                        Text("Flight History")
                                    }
                                )
                            }
                        ) { padding ->
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(padding)
                                    .padding(horizontal = 16.dp)
                            ) {
                                OutlinedTextField(
                                    value = historySearch,
                                    onValueChange = {
                                        historySearch = it
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = {
                                        Text("Search flight, reg, date...")
                                    },
                                    singleLine = true
                                )
 
                                Spacer(Modifier.height(12.dp))
 
                                if (history.isEmpty()) {
                                    Text("No saved flights yet.")
                                } else if (filteredHistory.isEmpty()) {
                                    Text("No matching flights found.")
                                } else {
                                    LazyColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(
                                            bottom = 20.dp
                                        ),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        items(
                                            filteredHistory,
                                            key = {
                                                "${it.storageIndex}-${it.date}"
                                            }
                                        ) { flight ->
                                            HistoryFlightCard(
                                                flight = flight,
                                                onClick = {
                                                    selectedFlight = flight
                                                    page = AppPage.HISTORY_DETAILS
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
 
                    AppPage.HISTORY_DETAILS -> {
                        val flight = selectedFlight
 
                        if (flight == null) {
                            page = AppPage.HISTORY
                        } else {
                            val visibleNames = (namesForTask(flight.taskType) + flight.timings.keys.filter { it.startsWith("Custom: ") }).distinct()
                            val taskStart = getTime(flight.timings, "Task Start", "Task Started")
                            val taskEnd = getTime(flight.timings, "Task End")
                            val chocksOn = getTime(flight.timings, "Chocks On")
                            val onBlock = getTime(flight.timings, "On Block")
                            val offBlock = getTime(flight.timings, "Off Block")
 
                            val byFirst = getTime(
                                flight.timings,
                                "BY First Bag",
                                "BY First Baggage"
                            )
                            val byLast = getTime(
                                flight.timings,
                                "BY Last Bag",
                                "BY Last Baggage"
                            )
                            val btFirst = getTime(
                                flight.timings,
                                "BT First Bag",
                                "BT First Baggage"
                            )
                            val btLast = getTime(
                                flight.timings,
                                "BT Last Bag",
                                "BT Last Baggage"
                            )
 
                            Scaffold(
                                topBar = {
                                    TopAppBar(
                                        title = {
                                            Text("Flight Details")
                                        },
                                        navigationIcon = {
                                            IconButton(
                                                onClick = {
                                                    page = AppPage.HISTORY
                                                }
                                            ) {
                                                Icon(
                                                    Icons.Default.ArrowBack,
                                                    contentDescription = "Back"
                                                )
                                            }
                                        }
                                    )
                                }
                            ) { padding ->
                                LazyColumn(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(padding)
                                        .padding(horizontal = 14.dp),
                                    contentPadding = PaddingValues(
                                        top = 8.dp,
                                        bottom = 24.dp
                                    ),
                                    verticalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    item {
                                        FlightInfoCard(flight)
                                        SavedLiveSummary(flight)
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(onClick = { timelineOpen = true }, modifier = Modifier.weight(1f)) { Text("Timeline") }
                                            OutlinedButton(onClick = { startNewTask(flight.taskType); registration = flight.registration; aircraft = flight.aircraft; stand = flight.stand; flightNo = flight.flightNo; departureFlightNo = flight.departureFlightNo }, modifier = Modifier.weight(1f)) { Text("Duplicate") }
                                        }
                                        Button(
                                            onClick = {
                                                prepareEdit(flight)
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Navy
                                            )
                                        ) {
                                            Text("EDIT FLIGHT")
                                        }
 
                                        Spacer(Modifier.height(8.dp))
 

                                        if (flight.taskType.endsWith("DEPARTURE") || flight.taskType.endsWith("TURNAROUND")) Text("Off-block vs STD: ${departureResult(flight)}", fontWeight = FontWeight.Bold, color = Navy)
                                        if (flight.etd.isNotBlank()) Text("ETD: ${flight.etdDate} ${flight.etd} • Off-block vs ETD: ${departureResult(flight, true)}", color = Navy)
                                    }
 
                                    item {
                                        Text(
                                            "Recorded Timings",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
 
                                    items(visibleNames) { name ->
                                        SavedTimingRow(
                                            name = name,
                                            time = displayTime(flight.timings[name]),
                                            bagCount = flight.bagCounts[name]
                                                ?.takeIf { it.isNotBlank() }
                                        )
                                    }
 
                            if (flight.taskType == "ARRIVAL" || flight.taskType == "TURNAROUND") {
                                item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) { tripReport(flight).forEach { (k,v) -> Text("$k: $v") } } } }
                            }
                            if (flight.taskType == "DEPARTURE" || flight.taskType == "TURNAROUND") {
                                item { SavedD15Card(flight.d15Entries) }
                                item { SavedOffloadCard(flight.offloadEntries) }
                            }
 
                                    item {
                                        SummaryCard(
                                            taskType = flight.taskType,
                                            taskDuration = formatDuration(secondsBetween(taskStart, taskEnd)),
                                            turnaround = formatDuration(
                                                secondsBetween(onBlock, offBlock)
                                            ),
                                            localFirst = formatDuration(
                                                secondsBetween(chocksOn, byFirst)
                                            ),
                                            localLast = formatDuration(
                                                secondsBetween(chocksOn, byLast)
                                            ),
                                            transferFirst = formatDuration(
                                                secondsBetween(chocksOn, btFirst)
                                            ),
                                            transferLast = formatDuration(
                                                secondsBetween(chocksOn, btLast)
                                            )
                                        )
                                    }
 
                                    item {
                                        Card(
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(16.dp)
                                            ) {
                                                Text(
                                                    "Notes",
                                                    fontWeight = FontWeight.Bold
                                                )
 
                                                Spacer(Modifier.height(6.dp))
 
                                                Text(
                                                    flight.notes.takeIf {
                                                        it.isNotBlank()
                                                    } ?: "No notes"
                                                )
                                            }
                                        }
                                    }
 
                                    item {
                                        OutlinedButton(
                                            onClick = {
                                                shareFlightAsPdf(flight)
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("SHARE AS PDF")
                                        }
 
                                        OutlinedButton(
                                            onClick = {
                                                shareFlightReport(flight)
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("SHARE AS TEXT")
                                        }
 
                                        OutlinedButton(
                                            onClick = {
                                                copyFlightReport(flight)
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("COPY FLIGHT DETAILS")
                                        }
 
                                        OutlinedButton(
                                            onClick = {
                                                flightToDelete = flight
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("DELETE FLIGHT")
                                        }
                                    }
                                }
                            }
                        }
                    }
 
                    AppPage.SHIFT_REPORT -> {
                        val shiftFlights = flightsForShift()
                        val shiftWindowValid = shiftWindowMillis() != null
                        val incompleteFlights = shiftFlights.filter { f ->
                            getTime(f.timings, "Task Start", "Task Started").isNullOrBlank() ||
                                getTime(f.timings, "Task End").isNullOrBlank()
                        }
                        val visibleShiftFlights = if (showIncompleteOnly) incompleteFlights else shiftFlights
                        val totalTaskSeconds = shiftFlights.mapNotNull { f ->
                            secondsBetween(
                                getTime(f.timings, "Task Start", "Task Started"),
                                getTime(f.timings, "Task End")
                            )
                        }.sum()

                        Scaffold(
                            topBar = { TopAppBar(title = { Text("Daily Shift Report") }) }
                        ) { padding ->
                            LazyColumn(
                                modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
                                contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                item {
                                    RampAdvancedReports(loadHistory(), { f -> departureVariance(f) }, { f -> departureVariance(f, true) })
                                    Text("Select shift window", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Navy)
                                    Text("Flights saved between the selected start and end date/time are included automatically.")
                                }

                                item {
                                    Text("Shift Start", fontWeight = FontWeight.Bold, color = Navy)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedButton(
                                            onClick = { showShiftDatePicker(shiftStartDate) { shiftStartDate = it } },
                                            modifier = Modifier.weight(1f).height(56.dp)
                                        ) { Text(shiftStartDate) }
                                        OutlinedButton(
                                            onClick = { showShiftTimePicker(shiftStart) { shiftStart = it } },
                                            modifier = Modifier.weight(1f).height(56.dp)
                                        ) { Text(shiftStart) }
                                    }
                                }

                                item {
                                    Text("Shift End", fontWeight = FontWeight.Bold, color = Navy)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedButton(
                                            onClick = { showShiftDatePicker(shiftEndDate) { shiftEndDate = it } },
                                            modifier = Modifier.weight(1f).height(56.dp)
                                        ) { Text(shiftEndDate) }
                                        OutlinedButton(
                                            onClick = { showShiftTimePicker(shiftEnd) { shiftEnd = it } },
                                            modifier = Modifier.weight(1f).height(56.dp)
                                        ) { Text(shiftEnd) }
                                    }
                                }

                                item {
                                    Text("Quick Shift", fontWeight = FontWeight.Bold, color = Navy)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                shiftEndDate = shiftStartDate
                                                shiftStart = "05:00"
                                                shiftEnd = "17:00"
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("DAY 05:00–17:00") }
                                        OutlinedButton(
                                            onClick = {
                                                shiftEndDate = nextDate(shiftStartDate)
                                                shiftStart = "17:00"
                                                shiftEnd = "05:00"
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("NIGHT 17:00–05:00") }
                                    }
                                }

                                if (!shiftWindowValid) {
                                    item {
                                        Text(
                                            "End date/time must be the same as or later than the start date/time.",
                                            color = Color(0xFFD31313),
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                item {
                                    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(16.dp)) {
                                            Text("Shift Summary", fontWeight = FontWeight.Bold, color = Navy)
                                            Spacer(Modifier.height(8.dp))
                                            Text("Window: $shiftStartDate $shiftStart → $shiftEndDate $shiftEnd")
                                            Text("Total Flights: ${shiftFlights.size}")
                                            Text("Arrival: ${shiftFlights.count { it.taskType == "ARRIVAL" }}")
                                            Text("Departure: ${shiftFlights.count { it.taskType == "DEPARTURE" }}")
                                            Text("Turnaround: ${shiftFlights.count { it.taskType == "TURNAROUND" }}")
                                            Text("Freighter: ${shiftFlights.count { it.taskType.startsWith("FREIGHTER_") }} (A ${shiftFlights.count { it.taskType == "FREIGHTER_ARRIVAL" }} / D ${shiftFlights.count { it.taskType == "FREIGHTER_DEPARTURE" }} / T ${shiftFlights.count { it.taskType == "FREIGHTER_TURNAROUND" }})")
                                            Text("Total Task Time: ${formatDuration(totalTaskSeconds)}", fontWeight = FontWeight.Bold, color = Navy)
                                            shiftMetrics(shiftFlights).forEach { (label, value) -> Text("$label: $value") }
                                            Text("Incomplete Tasks: ${incompleteFlights.size}", color = if (incompleteFlights.isEmpty()) Color(0xFF087A2F) else Color(0xFFD31313), fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("Show incomplete tasks only")
                                        Switch(
                                            checked = showIncompleteOnly,
                                            onCheckedChange = { showIncompleteOnly = it }
                                        )
                                    }
                                }

                                if (!shiftWindowValid) {
                                    item { Text("Select a valid shift window to view flights.") }
                                } else if (visibleShiftFlights.isEmpty()) {
                                    item {
                                        Text(
                                            if (showIncompleteOnly) "No incomplete tasks found for this shift."
                                            else "No saved flights found for this shift."
                                        )
                                    }
                                } else {
                                    items(visibleShiftFlights, key = { "shift-${it.storageIndex}-${it.date}" }) { flight ->
                                        HistoryFlightCard(flight = flight, onClick = { selectedFlight = flight; page = AppPage.HISTORY_DETAILS })
                                    }
                                }

                                item {
                                    Button(
                                        onClick = { shareShiftReportAsPdf(shiftFlights) },
                                        enabled = shiftWindowValid && shiftFlights.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth().height(54.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Navy)
                                    ) { Text("GENERATE & SHARE SHIFT PDF") }
                                }
                            }
                        }
                    }

                    AppPage.EDIT_SAVED_FLIGHT -> {
                        Scaffold(
                            topBar = {
                                TopAppBar(
                                    title = {
                                        Text("Edit Flight")
                                    },
                                    navigationIcon = {
                                        IconButton(
                                            onClick = {
                                                page = AppPage.HISTORY_DETAILS
                                            }
                                        ) {
                                            Icon(
                                                Icons.Default.ArrowBack,
                                                contentDescription = "Back"
                                            )
                                        }
                                    }
                                )
                            }
                        ) { padding ->
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(padding)
                                    .padding(horizontal = 14.dp),
                                contentPadding = PaddingValues(
                                    top = 8.dp,
                                    bottom = 24.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item {
                                    TaskBadge(selectedTaskType)
                                    LiveControls()
                                    SmartStampPanel()
                                }
 
                                item {
                                    OutlinedTextField(
                                        value = flightNo,
                                        onValueChange = {
                                            flightNo = it.uppercase(Locale.ROOT)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = {
                                            Text("Flight#")
                                        },
                                        singleLine = true
                                    )
                                }
 
                                item {
                                    OutlinedTextField(
                                        value = registration,
                                        onValueChange = {
                                            registration = it.uppercase(Locale.ROOT)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = {
                                            Text("A/C Regi:")
                                        },
                                        singleLine = true
                                    )
                                }
 
                                item {
                                    OutlinedTextField(
                                        value = aircraft,
                                        onValueChange = {
                                            aircraft = it.uppercase(Locale.ROOT)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = {
                                            Text("A/C Type")
                                        },
                                        singleLine = true
                                    )
                                }
 
                                item {
                                    OutlinedTextField(
                                        value = stand,
                                        onValueChange = {
                                            stand = it.uppercase(Locale.ROOT)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = {
                                            Text("Stand")
                                        },
                                        singleLine = true
                                    )
                                }
 
                                items(
                                    displayRowsForTask(selectedTaskType) + stamps.filter { it.name.startsWith("Custom: ") }.map { TaskDisplayRow(it.name) },
                                    key = { "edit-${it.left}-${it.right ?: ""}" }
                                ) { row ->
                                    val leftIndex = stamps.indexOfFirst { it.name == row.left }
                                    val rightIndex = row.right?.let { rightName -> stamps.indexOfFirst { it.name == rightName } } ?: -1
 
                                    if (row.left == "BY First Bag" || row.left == "BT First Bag") {
                                    val kind = row.left.substringBefore(" ")
                                    BaggageTripCard(kind, readTrips(bagCounts, kind), stamps.firstOrNull { it.name == "Chocks On" }?.time,
                                        status = bagCounts["status_$kind"] ?: "Open",
                                        onStatus = { status -> bagCounts["status_$kind"] = status; if (status == "N/A") bagCounts["trip_$kind"] = "[]"; syncTripStamps(); persistDraft() },
                                        onChange = { trips ->
                                            bagCounts["trip_$kind"] = encodeTrips(trips)
                                            syncTripStamps()
                                            persistDraft()
                                        })
                                } else if (row.left == "D-15 Baggage Received") {
                                        D15BagsCard(
                                            entries = d15Entries,
                                            onAdd = { d15Entries.add(D15Entry("", currentTime())) },
                                            onPiecesChange = { index, value -> if (value.all { it.isDigit() }) d15Entries[index] = d15Entries[index].copy(pieces = value) },
                                            onTimeChange = { index, value -> d15Entries[index] = d15Entries[index].copy(time = value) },
                                            onDelete = { index -> d15Entries.removeAt(index) }
                                        )
                                    } else {
                                        TaskTimingRow(
                                            row = row,
                                            leftStamp = stamps.getOrNull(leftIndex),
                                            rightStamp = stamps.getOrNull(rightIndex),
                                            leftBagCount = bagCounts[row.left] ?: "",
                                            onLeftBagCountChange = { value -> if (value.all { it.isDigit() }) bagCounts[row.left] = value },
                                            onLeftRecord = { if (leftIndex >= 0) record(leftIndex) },
                                            onLeftEdit = { if (leftIndex >= 0) editStamp(leftIndex) },
                                            onLeftReset = { if (leftIndex >= 0) resetStamp(leftIndex) },
                                            onRightRecord = { if (rightIndex >= 0) record(rightIndex) },
                                            onRightEdit = { if (rightIndex >= 0) editStamp(rightIndex) },
                                            onRightReset = { if (rightIndex >= 0) resetStamp(rightIndex) },
                                            taskType = selectedTaskType
                                        )
                                    }
 
                                    if (row.left == "Last Bag Received" && (selectedTaskType == "DEPARTURE" || selectedTaskType == "TURNAROUND")) {
                                        Spacer(Modifier.height(9.dp))
                                        BagsOffloadCard(
                                            entries = offloadEntries,
                                            onAdd = { offloadEntries.add(OffloadEntry(startTime = currentTime())) },
                                            onChange = { index, entry -> offloadEntries[index] = entry },
                                            onDelete = { index -> offloadEntries.removeAt(index) }
                                        )
                                    }
                                }
 
                                item {
                                    if (selectedTaskType.isNotBlank()) {
                                        DelayRemarksPanel { reason, minutes, detail ->
                                            val line = "Delay: $reason | ${minutes.ifBlank { "Not recorded" }} min | $detail"
                                            notes = listOf(notes, line).filter { it.isNotBlank() }.joinToString("\n")
                                        }
                                    }
                                }
                                item {
                                    OutlinedTextField(
                                        value = notes,
                                        onValueChange = {
                                            notes = it
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp),
                                        label = {
                                            Text("Notes")
                                        }
                                    )
                                }
 
                                item {
                                    Button(
                                        onClick = {
                                            checkMissingAndSave(isUpdate = true)
                                        },
                                        enabled =
                                            flightNo.isNotBlank() &&
                                                registration.isNotBlank() &&
                                                aircraft.isNotBlank() &&
                                                stand.isNotBlank(),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(54.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = Navy
                                        )
                                    ) {
                                        Text("UPDATE FLIGHT")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun RampRecordProgress(names: List<String>, times: Map<String, String>) {
    val relevant = names.filter { it != "D-15 Baggage Received" }
    val done = relevant.count { validClock(times[it]) || times[it] == "N/A" }
    val progress = if (relevant.isEmpty()) 0f else done.toFloat() / relevant.size
    Text("Recorded stamps: $done / ${relevant.size}", style = MaterialTheme.typography.labelMedium)
    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
    Text("Recording progress only • Follow SOP", style = MaterialTheme.typography.labelSmall)
}

@Composable
fun RampSplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xFF061B3A),
                        Color(0xFF0B3A78),
                        Color(0xFF071426)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(R.drawable.ramp360_icon),
                contentDescription = "Ramp360 logo",
                modifier = Modifier.size(96.dp)
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "RAMP360",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )

            Spacer(Modifier.height(10.dp))
            Text(
                text = "SMART RAMP OPERATIONS",
                style = MaterialTheme.typography.titleMedium,
                color = Color.White.copy(alpha = 0.86f)
            )
            Spacer(Modifier.height(36.dp))
            Text(
                text = "Developed by",
                color = Color.White.copy(alpha = 0.72f)
            )
            Text(
                text = "Abid Peediyakkal",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = "ACCURATE TRACKING • SMARTER OPERATIONS",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF9ED5FF)
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "VERSION 3.0 • RC9",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.60f)
            )
        }
    }
}
 
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FlightSetupScreen(
    taskType: String,
    flightNo: String,
    departureFlightNo: String,
    sta: String,
    std: String,
    registration: String,
    aircraft: String,
    stand: String,
    flightDate: String,
    departureDate: String,
    onFlightNoChange: (String) -> Unit,
    onDepartureFlightNoChange: (String) -> Unit,
    onStaChange: (String) -> Unit,
    onStdChange: (String) -> Unit,
    onRegistrationChange: (String) -> Unit,
    onAircraftChange: (String) -> Unit,
    onStandChange: (String) -> Unit,
    onFlightDateClick: () -> Unit,
    onDepartureDateClick: () -> Unit,
    onTaskTypeChange: (String) -> Unit,
    templatePanel: @Composable () -> Unit = {},
    onBack: () -> Unit,
    onStart: () -> Unit
) {
    val scheduleReady = when (taskType) {
        "ARRIVAL" -> sta.isNotBlank()
        "DEPARTURE" -> std.isNotBlank()
        "FREIGHTER_ARRIVAL" -> sta.isNotBlank()
        "FREIGHTER_DEPARTURE" -> std.isNotBlank()
        "FREIGHTER_TURNAROUND" -> departureFlightNo.isNotBlank() && sta.isNotBlank() && std.isNotBlank()
        else -> departureFlightNo.isNotBlank() && sta.isNotBlank() && std.isNotBlank()
    }
    val dateReady = flightDate.isNotBlank() &&
        if (taskType == "TURNAROUND" || taskType == "FREIGHTER_TURNAROUND") departureDate.isNotBlank() else true
    val allFieldsReady =
        flightNo.isNotBlank() && scheduleReady && dateReady &&
            registration.isNotBlank() && aircraft.isNotBlank() && stand.isNotBlank()
 
    val themeColor = when (taskType) {
        "ARRIVAL" -> Color(0xFF087A2F)
        "DEPARTURE" -> Color(0xFF1754BD)
        "FREIGHTER_ARRIVAL", "FREIGHTER_DEPARTURE", "FREIGHTER_TURNAROUND" -> Color(0xFF7541B5)
        else -> Color(0xFFD31313)
    }
    val themeDark = when (taskType) {
        "ARRIVAL" -> Color(0xFF04551F)
        "DEPARTURE" -> Color(0xFF103477)
        "FREIGHTER_ARRIVAL", "FREIGHTER_DEPARTURE", "FREIGHTER_TURNAROUND" -> Color(0xFF452477)
        else -> Color(0xFF9D0808)
    }
 
    Scaffold(
        containerColor = Color.White,
        topBar = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                themeDark,
                                themeColor
                            )
                        )
                    )
                    .statusBarsPadding()
                    .padding(
                        start = 8.dp,
                        end = 20.dp,
                        top = 10.dp,
                        bottom = 18.dp
                    )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.Default.ArrowBack,
                            contentDescription = "Back",
                            tint = Color.White
                        )
                    }
 
                    Column(
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            taskType,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
 
                        Text(
                            "Create New ${taskType.lowercase().replaceFirstChar { it.uppercase() }} Flight",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White.copy(alpha = 0.88f)
                        )
                    }
 
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White.copy(alpha = 0.15f)
                    ) {
                        Text(
                            "✈",
                            modifier = Modifier.padding(
                                horizontal = 16.dp,
                                vertical = 12.dp
                            ),
                            style = MaterialTheme.typography.headlineMedium,
                            color = Color.White
                        )
                    }
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.White),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = 22.dp,
                bottom = 28.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item { templatePanel() }
            item {
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.elevatedCardColors(
                        containerColor = SoftBlue
                    )
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.size(58.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = themeColor
                        ) {
                            Box(
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "✈",
                                    style = MaterialTheme.typography.headlineMedium,
                                    color = Color.White
                                )
                            }
                        }
 
                        Spacer(Modifier.width(16.dp))
 
                        Column {
                            Text(
                                "${taskType.replace("_", " • ")} FLIGHT",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = themeColor
                            )
 
                            Spacer(Modifier.height(3.dp))
 
                            Text(
                                "Record timing of ramp tasks",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.DarkGray
                            )
                        }
                    }
                }
            }
 
            if (taskType == "TURNAROUND") {
                item {
                    FlightSetupFieldPair(
                        leftValue = flightNo, leftOnValueChange = onFlightNoChange,
                        leftTitle = "Arrival Flight#", leftHint = "Flight no.", leftSymbol = "✈",
                        rightValue = sta, rightOnValueChange = onStaChange,
                        rightTitle = "STA", rightHint = "HH:mm", rightSymbol = "◷"
                    )
                }
                item {
                    FlightSetupFieldPair(
                        leftValue = departureFlightNo, leftOnValueChange = onDepartureFlightNoChange,
                        leftTitle = "Departure Flight#", leftHint = "Flight no.", leftSymbol = "✈",
                        rightValue = std, rightOnValueChange = onStdChange,
                        rightTitle = "STD", rightHint = "HH:mm", rightSymbol = "◷"
                    )
                }
            } else if (taskType.startsWith("FREIGHTER_")) {
                item {
                    Text("Cargo Operation", fontWeight = FontWeight.Bold, color = themeColor)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "FREIGHTER_ARRIVAL" to "ARRIVAL",
                            "FREIGHTER_DEPARTURE" to "DEPARTURE",
                            "FREIGHTER_TURNAROUND" to "TURNAROUND"
                        ).forEach { (type, label) ->
                            FilterChip(
                                selected = taskType == type,
                                onClick = { onTaskTypeChange(type) },
                                label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
                if (taskType == "FREIGHTER_TURNAROUND") {
                    item {
                        FlightSetupFieldPair(
                            leftValue = flightNo, leftOnValueChange = onFlightNoChange,
                            leftTitle = "Arrival Flight#", leftHint = "Flight no.", leftSymbol = "✈",
                            rightValue = sta, rightOnValueChange = onStaChange,
                            rightTitle = "STA", rightHint = "HH:mm", rightSymbol = "◷"
                        )
                    }
                    item {
                        FlightSetupFieldPair(
                            leftValue = departureFlightNo, leftOnValueChange = onDepartureFlightNoChange,
                            leftTitle = "Departure Flight#", leftHint = "Flight no.", leftSymbol = "✈",
                            rightValue = std, rightOnValueChange = onStdChange,
                            rightTitle = "STD", rightHint = "HH:mm", rightSymbol = "◷"
                        )
                    }
                } else {
                    item {
                        FlightSetupFieldPair(
                            leftValue = flightNo, leftOnValueChange = onFlightNoChange,
                            leftTitle = "Flight#", leftHint = "Flight no.", leftSymbol = "✈",
                            rightValue = if (taskType == "FREIGHTER_ARRIVAL") sta else std,
                            rightOnValueChange = if (taskType == "FREIGHTER_ARRIVAL") onStaChange else onStdChange,
                            rightTitle = if (taskType == "FREIGHTER_ARRIVAL") "STA" else "STD",
                            rightHint = "HH:mm", rightSymbol = "◷"
                        )
                    }
                }
            } else {
                item {
                    FlightSetupFieldPair(
                        leftValue = flightNo, leftOnValueChange = onFlightNoChange,
                        leftTitle = "Flight#", leftHint = "Flight no.", leftSymbol = "✈",
                        rightValue = if (taskType == "ARRIVAL") sta else std,
                        rightOnValueChange = if (taskType == "ARRIVAL") onStaChange else onStdChange,
                        rightTitle = if (taskType == "ARRIVAL") "STA" else "STD",
                        rightHint = "HH:mm", rightSymbol = "◷"
                    )
                }
            }
 
            item {
                FlightSetupFieldPair(
                    leftValue = registration, leftOnValueChange = onRegistrationChange,
                    leftTitle = "A/C Regi:", leftHint = "A/C Regi:", leftSymbol = "▣",
                    rightValue = aircraft, rightOnValueChange = onAircraftChange,
                    rightTitle = "A/C Type", rightHint = "e.g. A350", rightSymbol = "✈"
                )
            }
 
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(Modifier.weight(1f)) {
                        FlightSetupField(
                            value = stand, onValueChange = onStandChange,
                            title = "Stand", hint = "Stand", symbol = "▤"
                        )
                    }
                    ElevatedCard(
                        modifier = Modifier.weight(1f).clickable { onFlightDateClick() },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.elevatedCardColors(containerColor = Color.White)
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(if (taskType == "TURNAROUND" || taskType == "FREIGHTER_TURNAROUND") "Arrival Date" else "Flight Date", fontWeight = FontWeight.Bold, color = Navy)
                            Spacer(Modifier.height(12.dp))
                            Text(flightDate, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(4.dp))
                            Text("Tap to change", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        }
                    }
                }
            }

            if (taskType == "TURNAROUND" || taskType == "FREIGHTER_TURNAROUND") {
                item {
                    ElevatedCard(
                        modifier = Modifier.fillMaxWidth().clickable { onDepartureDateClick() },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.elevatedCardColors(containerColor = Color.White)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("Departure Date", fontWeight = FontWeight.Bold, color = Navy)
                                Spacer(Modifier.height(6.dp))
                                Text(departureDate, fontWeight = FontWeight.SemiBold)
                            }
                            Text("Tap to change", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        }
                    }
                }
            }
 
            item {
                Button(
                    onClick = onStart,
                    enabled = allFieldsReady,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = themeColor,
                        disabledContainerColor = Color(0xFFD9DEE8)
                    )
                ) {
                    Text(
                        "▣   SAVE & START TASK",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
 
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = PaleBlue
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "ⓘ",
                            style = MaterialTheme.typography.titleLarge,
                            color = themeColor
                        )
 
                        Spacer(Modifier.width(12.dp))
 
                        Column {
                            Text(
                                "All fields are required to start tracking",
                                fontWeight = FontWeight.SemiBold,
                                color = themeColor
                            )
 
                            Text(
                                "Please enter complete flight details to continue",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.DarkGray
                            )
                        }
                    }
                }
            }
        }
    }
}
 
@Composable
fun FlightSetupFieldPair(
    leftValue: String, leftOnValueChange: (String) -> Unit, leftTitle: String, leftHint: String, leftSymbol: String,
    rightValue: String, rightOnValueChange: (String) -> Unit, rightTitle: String, rightHint: String, rightSymbol: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.weight(1f)) {
            FlightSetupField(leftValue, leftOnValueChange, leftTitle, leftHint, leftSymbol)
        }
        Box(Modifier.weight(1f)) {
            FlightSetupField(rightValue, rightOnValueChange, rightTitle, rightHint, rightSymbol)
        }
    }
}
 
@Composable
fun FlightSetupField(
    value: String,
    onValueChange: (String) -> Unit,
    title: String,
    hint: String,
    symbol: String
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = Color.White
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(54.dp),
                shape = RoundedCornerShape(14.dp),
                color = PaleBlue
            ) {
                Box(
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        symbol,
                        style = MaterialTheme.typography.titleLarge,
                        color = Navy,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
 
            Spacer(Modifier.width(12.dp))
 
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    "$title *",
                    fontWeight = FontWeight.Bold,
                    color = Navy
                )
 
                OutlinedTextField(
                    value = value,
                    onValueChange = { input -> if (hint != "HH:mm" || (input.length <= 5 && input.all { it.isDigit() || it == ':' })) onValueChange(input) },
                    isError = hint == "HH:mm" && value.isNotBlank() && !validClock(value),
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = {
                        Text(hint)
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = RoyalBlue,
                        unfocusedBorderColor = Color.Transparent
                    )
                )
            }
        }
    }
}
 
@Composable
fun OperationCard(
    title: String,
    subtitle: String,
    symbol: String,
    onClick: () -> Unit
) {
    val cardBrush = when (title) {
        "ARRIVAL" -> Brush.horizontalGradient(
            listOf(Color(0xFF04551F), Color(0xFF087A2F))
        )
 
        "DEPARTURE" -> Brush.horizontalGradient(
            listOf(Color(0xFF103477), Color(0xFF1754BD))
        )

        "FREIGHTER" -> Brush.horizontalGradient(
            listOf(Color(0xFF452477), Color(0xFF7541B5))
        )
 
        else -> Brush.horizontalGradient(
            listOf(Color(0xFF9D0808), Color(0xFFD31313))
        )
    }
 
    Card(modifier = Modifier.fillMaxWidth().heightIn(min = 88.dp).clickable { onClick() }, shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().background(cardBrush).padding(10.dp)) {
            Text(symbol, style = MaterialTheme.typography.titleLarge, color = Color.White)
            Spacer(Modifier.height(5.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color.White)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.White)
        }
    }
}
 
@Composable
fun TaskBadge(taskType: String) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = PaleBlue
    ) {
        Text(
            taskType.replace("_", " • "),
            modifier = Modifier.padding(
                horizontal = 16.dp,
                vertical = 8.dp
            ),
            fontWeight = FontWeight.Bold,
            color = Navy
        )
    }
}
 
@Composable
fun TaskTimingRow(
    row: TaskDisplayRow,
    leftStamp: Stamp?,
    rightStamp: Stamp?,
    leftBagCount: String,
    onLeftBagCountChange: (String) -> Unit,
    onLeftRecord: () -> Unit,
    onLeftEdit: () -> Unit,
    onLeftReset: () -> Unit,
    onRightRecord: () -> Unit,
    onRightEdit: () -> Unit,
    onRightReset: () -> Unit,
    taskType: String
) {
    val themeColor = when (taskType) {
        "ARRIVAL" -> Color(0xFF087A2F)
        "DEPARTURE" -> Color(0xFF1754BD)
        "FREIGHTER_ARRIVAL", "FREIGHTER_DEPARTURE", "FREIGHTER_TURNAROUND" -> Color(0xFF7541B5)
        else -> Color(0xFFD31313)
    }
 
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        if (row.countOnly) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            ) {
                Text(
                    text = row.left,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
 
                Spacer(Modifier.height(10.dp))
 
                OutlinedTextField(
                    value = leftBagCount,
                    onValueChange = onLeftBagCountChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Bag Count (No Time Stamp)") },
                    singleLine = true
                )
            }
        } else if (row.right == null) {
            TimestampCell(
                label = row.left,
                stamp = leftStamp,
                onRecord = onLeftRecord,
                onEdit = onLeftEdit,
                onReset = onLeftReset,
                themeColor = themeColor,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp)
            )
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                TimestampCell(
                    label = row.left,
                    stamp = leftStamp,
                    onRecord = onLeftRecord,
                    onEdit = onLeftEdit,
                    onReset = onLeftReset,
                    themeColor = themeColor,
                    modifier = Modifier.weight(1f)
                )
 
                TimestampCell(
                    label = row.right,
                    stamp = rightStamp,
                    onRecord = onRightRecord,
                    onEdit = onRightEdit,
                    onReset = onRightReset,
                    themeColor = themeColor,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}
 
@Composable
fun TimestampCell(
    label: String,
    stamp: Stamp?,
    onRecord: () -> Unit,
    onEdit: () -> Unit,
    onReset: () -> Unit,
    themeColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = themeColor
        )
 
        Spacer(Modifier.height(8.dp))
 
        if (stamp?.time.isNullOrBlank()) {
            Button(
                onClick = onRecord,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = themeColor
                ),
                contentPadding = PaddingValues(
                    horizontal = 8.dp,
                    vertical = 10.dp
                )
            ) {
                Text("RECORD")
            }
            TextButton(onClick = onEdit) { Text("EDIT / N/A", color = themeColor) }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                color = themeColor.copy(alpha = 0.08f)
            ) {
                Text(
                    text = stamp?.time ?: "",
                    modifier = Modifier.padding(
                        horizontal = 10.dp,
                        vertical = 10.dp
                    ),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    fontWeight = FontWeight.Bold,
                    color = themeColor
                )
            }
 
            Spacer(Modifier.height(6.dp))
 
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                TextButton(
                    onClick = onEdit,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Text("EDIT", color = themeColor)
                }
 
                TextButton(
                    onClick = onReset,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(4.dp)
                ) {
                    Text("RESET", color = themeColor)
                }
            }
        }
    }
}
 
@Composable
fun TimingCard(
    stamp: Stamp,
    bagCount: String,
    onBagCountChange: (String) -> Unit,
    onRecord: () -> Unit,
    onEdit: () -> Unit,
    onReset: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp)
        ) {
            Text(
                stamp.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
 
            if (stamp.name == "D-15 Baggage Received") {
                Spacer(Modifier.height(10.dp))
 
                OutlinedTextField(
                    value = bagCount,
                    onValueChange = onBagCountChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Bag Count (No Time Stamp)") },
                    singleLine = true
                )
            } else {
                Spacer(Modifier.height(10.dp))
 
                if (stamp.time.isNullOrBlank()) {
                    Button(
                        onClick = onRecord,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Navy
                        )
                    ) {
                        Text("RECORD TIME")
                    }
                } else {
                    Text(
                        text = "✓ ${stamp.time}",
                        color = RoyalBlue,
                        fontWeight = FontWeight.Bold
                    )
 
                    Spacer(Modifier.height(8.dp))
 
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onEdit,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("EDIT")
                        }
 
                        OutlinedButton(
                            onClick = onReset,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("RESET")
                        }
                    }
                }
            }
        }
    }
}
 
@Composable
fun D15BagsCard(
    entries: List<D15Entry>,
    onAdd: () -> Unit,
    onPiecesChange: (Int, String) -> Unit,
    onTimeChange: (Int, String) -> Unit,
    onDelete: (Int) -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text("D-15 Bags Received", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = RoyalBlue)
            Spacer(Modifier.height(8.dp))
            if (entries.isEmpty()) Text("Add each late baggage batch with pieces and received time.", style = MaterialTheme.typography.bodySmall)
            entries.forEachIndexed { index, entry ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = entry.pieces, onValueChange = { onPiecesChange(index, it) }, modifier = Modifier.weight(1f), label = { Text("Pieces") }, singleLine = true)
                    OutlinedTextField(value = entry.time, onValueChange = { onTimeChange(index, it) }, modifier = Modifier.weight(1f), label = { Text("Time") }, singleLine = true)
                    TextButton(onClick = { onDelete(index) }) { Text("DEL", color = Color(0xFFD31313)) }
                }
            }
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text("+ ADD ENTRY") }
            Spacer(Modifier.height(6.dp))
            Text("Total D-15 Bags: ${entries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs", fontWeight = FontWeight.Bold, color = RoyalBlue)
        }
    }
}
 
@Composable
fun BagsOffloadCard(
    entries: List<OffloadEntry>,
    onAdd: () -> Unit,
    onChange: (Int, OffloadEntry) -> Unit,
    onDelete: (Int) -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text("Bags Offload", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color(0xFFC66A00))
            Spacer(Modifier.height(8.dp))
            entries.forEachIndexed { index, entry ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = entry.startTime, onValueChange = { onChange(index, entry.copy(startTime = it)) }, modifier = Modifier.weight(1f), label = { Text("Start") }, singleLine = true)
                    OutlinedTextField(value = entry.endTime, onValueChange = { onChange(index, entry.copy(endTime = it)) }, modifier = Modifier.weight(1f), label = { Text("End") }, singleLine = true)
                    OutlinedTextField(value = entry.pieces, onValueChange = { if (it.all { c -> c.isDigit() }) onChange(index, entry.copy(pieces = it)) }, modifier = Modifier.weight(1f), label = { Text("Pieces") }, singleLine = true)
                    TextButton(onClick = { onDelete(index) }) { Text("DEL", color = Color(0xFFD31313)) }
                }
            }
            OutlinedButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) { Text("+ ADD ENTRY") }
            Spacer(Modifier.height(6.dp))
            Text("Total Offloaded: ${entries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs", fontWeight = FontWeight.Bold, color = Color(0xFFC66A00))
        }
    }
}
 
@Composable
fun SavedD15Card(entries: List<D15Entry>) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text("D-15 Bags Received", fontWeight = FontWeight.Bold, color = RoyalBlue)
            entries.forEachIndexed { i, e -> Text("Batch ${i + 1}: ${e.pieces.ifBlank { "—" }} pcs • ${e.time.ifBlank { "—" }}") }
            Text("Total: ${entries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs", fontWeight = FontWeight.Bold)
        }
    }
}
 
@Composable
fun SavedOffloadCard(entries: List<OffloadEntry>) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Text("Bags Offload", fontWeight = FontWeight.Bold, color = Color(0xFFC66A00))
            if (entries.isEmpty()) Text("No offload entries")
            entries.forEachIndexed { i, e -> Text("${i + 1}. ${e.startTime.ifBlank { "—" }} → ${e.endTime.ifBlank { "—" }} • ${e.pieces.ifBlank { "—" }} pcs") }
            Text("Total Offloaded: ${entries.sumOf { it.pieces.toIntOrNull() ?: 0 }} pcs", fontWeight = FontWeight.Bold)
        }
    }
}
 
@Composable
fun SummaryCard(
    taskType: String,
    taskDuration: String,
    turnaround: String,
    localFirst: String,
    localLast: String,
    transferFirst: String,
    transferLast: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = SoftBlue
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                "Automatic Timings",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = Navy
            )
 
            Spacer(Modifier.height(8.dp))
 
            Text(
                "Total Task Duration: $taskDuration",
                fontWeight = FontWeight.Bold,
                color = RoyalBlue
            )
            Spacer(Modifier.height(6.dp))
 
            if (taskType == "TURNAROUND") {
                Text(
                    "Turnaround: $turnaround",
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(6.dp))
            }
 
            if (
                taskType == "ARRIVAL" ||
                taskType == "TURNAROUND"
            ) {
                Text(
                    "Baggage Delivery • From Chocks On",
                    fontWeight = FontWeight.Bold,
                    color = RoyalBlue
                )
 
                Spacer(Modifier.height(5.dp))
 
                Text("Local (BY) First Bag: $localFirst")
                Text("Local (BY) Last Bag: $localLast")
                Text("Transfer (BT) First Bag: $transferFirst")
                Text("Transfer (BT) Last Bag: $transferLast")
            }
 
            if (taskType == "DEPARTURE") {
                Text("Departure timings are recorded above.")
            }
        }
    }
}
 
@Composable
fun HistoryFlightCard(
    flight: SavedFlight,
    onClick: () -> Unit
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    flight.flightNo,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = Navy
                )
 
                TaskBadge(flight.taskType)
            }
 
            Spacer(Modifier.height(8.dp))
 
            Text("${flight.registration} • ${flight.aircraft}")
            Text("Stand ${flight.stand} • ${flight.date}")
 
            Spacer(Modifier.height(8.dp))
 
            Text(
                "Tap to view full details",
                color = RoyalBlue
            )
        }
    }
}
 
@Composable
fun FlightInfoCard(
    flight: SavedFlight
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    flight.flightNo,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Navy
                )
 
                TaskBadge(flight.taskType)
            }
 
            Spacer(Modifier.height(8.dp))
 
            @Composable
            fun detailPair(leftLabel: String, leftValue: String, rightLabel: String, rightValue: String) {
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(leftLabel, style = MaterialTheme.typography.labelMedium, color = Color.Gray)
                        Text(leftValue.ifBlank { "—" }, fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(rightLabel, style = MaterialTheme.typography.labelMedium, color = Color.Gray)
                        Text(rightValue.ifBlank { "—" }, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
 
            if (flight.taskType == "TURNAROUND") {
                detailPair("Arrival Flight#", flight.flightNo, "STA", flight.sta)
                detailPair("Departure Flight#", flight.departureFlightNo, "STD", flight.std)
            } else if (flight.taskType == "ARRIVAL") {
                detailPair("Flight#", flight.flightNo, "STA", flight.sta)
            } else if (flight.taskType == "FREIGHTER_ARRIVAL") {
                detailPair("Flight#", flight.flightNo, "STA", flight.sta)
            } else if (flight.taskType == "FREIGHTER_DEPARTURE") {
                detailPair("Flight#", flight.flightNo, "STD", flight.std)
            } else if (flight.taskType == "FREIGHTER_TURNAROUND") {
                detailPair("Arrival Flight#", flight.flightNo, "STA", flight.sta)
                detailPair("Departure Flight#", flight.departureFlightNo, "STD", flight.std)
            } else {
                detailPair("Flight#", flight.flightNo, "STD", flight.std)
            }
            detailPair("A/C Regi:", flight.registration, "A/C Type", flight.aircraft)
            detailPair("Stand", flight.stand, "Date", flight.date)
        }
    }
}
 
@Composable
fun SavedTimingRow(
    name: String,
    time: String,
    bagCount: String? = null
) {
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                name,
                modifier = Modifier.weight(1f),
                fontWeight = FontWeight.Medium
            )
 
            Column(
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    time,
                    color = RoyalBlue,
                    fontWeight = FontWeight.Bold
                )
 
                if (!bagCount.isNullOrBlank()) {
                    Text(
                        "Count: $bagCount",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}


private fun departureTargetMillis(date: String, time: String): Long? {
    if (!Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]").matches(time.trim())) return null
    return runCatching {
        SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("Asia/Dubai")
        }.parse("$date ${time.trim()}")?.time
    }.getOrNull()
}

@Composable
private fun DepartureCountdownCard(std: String, date: String, completed: Boolean, label: String = "STD", alerts: Boolean = false) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var previous by remember(std, date, alerts) { mutableStateOf<Long?>(null) }
    val target = remember(std, date) { departureTargetMillis(date, std) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(target, completed, alerts) {
        if (!completed && target != null) {
            while (true) {
                now = System.currentTimeMillis()
                val left = target - now
                val old = previous
                if (alerts && old != null && listOf(900000L, 300000L).any { old > it && left <= it && left > 0 }) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                previous = left
                delay(1000)
            }
        }
    }
    val remaining = target?.minus(now) ?: 0L
    val dark = MaterialTheme.colorScheme.background == darkColorScheme().background
    val color = when {
        completed -> if (dark) Color(0xFF86EFAC) else Color(0xFF087A2F)
        target == null -> MaterialTheme.colorScheme.onSurface
        remaining <= 0L -> if (dark) Color(0xFFFCA5A5) else Color(0xFFB91C1C)
        remaining <= 900000L -> if (dark) Color(0xFFFCD34D) else Color(0xFFB45309)
        else -> if (dark) Color(0xFF86EFAC) else Color(0xFF087A2F)
    }
    val seconds = if (remaining > 0) (remaining + 999) / 1000 else -remaining / 1000
    val clock = String.format(Locale.US, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.10f))) {
        Column(Modifier.fillMaxWidth().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$label • $date • $std (UAE)", color = color, fontWeight = FontWeight.SemiBold)
            Text(when {
                completed -> if (label in setOf("STA", "ETA")) "ARRIVED" else "DEPARTED"
                target == null -> "Enter valid $label (HH:mm)"
                remaining < 0 -> "OVERDUE • $label"
                else -> "TIME REMAINING TO $label"
            }, color = color, style = MaterialTheme.typography.labelLarge)
            if (!completed && target != null) {
                Text(clock, color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineLarge)
                Text("Hours : Minutes : Seconds", color = color)
            }
            if (!completed && target != null && label !in setOf("STA", "ETA")) {
                val milestoneFormat = SimpleDateFormat("dd/MM HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("Asia/Dubai") }
                Text(listOf(60, 45, 30, 15, 10, 5).joinToString("   •   ") { "D-$it ${milestoneFormat.format(Date(target - it * 60000L))}" }, style = MaterialTheme.typography.bodySmall)
                Text("Schedule reference only • Follow SOP", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun DelayRemarksPanel(onAdd: (String, String, String) -> Unit) {
    var reason by remember { mutableStateOf("") }
    var minutes by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Delay Remarks", fontWeight = FontWeight.Bold)
        Box {
            OutlinedButton(onClick = { expanded = true }) { Text(reason.ifBlank { "Select delay reason" }) }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                listOf("Trolley Shortage", "Late Hold Opening", "Baggage System Issue", "Late Baggage", "Late Cargo", "Late LIR/NOTOC", "Equipment Breakdown", "Manpower Shortage", "Aircraft Technical Issue", "Other").forEach { r ->
                    DropdownMenuItem(text = { Text(r) }, onClick = { reason = r; expanded = false })
                }
            }
        }
        OutlinedTextField(value = minutes, onValueChange = { minutes = it.filter(Char::isDigit).take(4) }, label = { Text("Delay minutes (optional)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = detail, onValueChange = { detail = it }, label = { Text("Additional remarks") }, modifier = Modifier.fillMaxWidth())
        OutlinedButton(enabled = reason.isNotBlank(), onClick = { onAdd(reason, minutes, detail); reason = ""; minutes = ""; detail = "" }) { Text("ADD TO NOTES") }
    }
}

private fun validClock(t: String?): Boolean = t != null && Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]").matches(t)
private fun uaeFormat(ms: Long, pattern: String): String = SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("Asia/Dubai") }.format(Date(ms))
private fun eventNear(date: String, clock: String?, reference: Long?): Long? {
    val base = departureTargetMillis(date, clock ?: "") ?: return null
    return if (reference == null) base else listOf(base - 86400000L, base, base + 86400000L).minByOrNull { kotlin.math.abs(it - reference) }
}
private fun effectiveDeparture(type: String, std: String, depDate: String, sta: String, arrDate: String, eta: String, etaDate: String, mgt: String, manual: Boolean, etd: String, etdDate: String, times: Map<String,String>): Long? {
    val scheduled = departureTargetMillis(depDate, std)
    if (manual || !type.endsWith("TURNAROUND")) return departureTargetMillis(etdDate.ifBlank { depDate }, etd) ?: scheduled
    val minimum = mgt.toLongOrNull()?.takeIf { it > 0 } ?: return scheduled
    val expected = departureTargetMillis(etaDate.ifBlank { arrDate }, eta) ?: departureTargetMillis(arrDate, sta)
    val arrival = eventNear(arrDate, times["On Block"], expected) ?: expected ?: return scheduled
    val earliest = arrival + minimum * 60000L
    return maxOf(scheduled ?: earliest, earliest)
}
private fun groundReport(f: SavedFlight): List<Pair<String,String>> {
    val result = mutableListOf<Pair<String,String>>()
    if (f.eta.isNotBlank()) result.add("ETA" to "${f.etaDate.ifBlank { f.flightDate }} ${f.eta}")
    if (!f.taskType.endsWith("TURNAROUND")) return result
    val sta = departureTargetMillis(f.flightDate, f.sta)
    val std = departureTargetMillis(f.departureDate, f.std)
    val on = eventNear(f.flightDate, f.timings["On Block"], departureTargetMillis(f.etaDate.ifBlank { f.flightDate }, f.eta) ?: sta)
    val off = eventNear(f.departureDate, f.timings["Off Block"], departureTargetMillis(f.etdDate.ifBlank { f.departureDate }, f.etd) ?: std)
    val target = effectiveDeparture(f.taskType,f.std,f.departureDate,f.sta,f.flightDate,f.eta,f.etaDate,f.mgt,f.manualEtd,f.etd,f.etdDate,f.timings)
    result.add("Minimum ground time" to (f.mgt.toLongOrNull()?.let { "$it min" } ?: "Not set"))
    if (sta != null && std != null && std >= sta) result.add("Planned ground time" to "${(std-sta)/60000} min")
    if (on != null && target != null && target >= on) result.add("Estimated ground time" to "${(target-on)/60000} min")
    if (on != null && off != null && off >= on) result.add("Actual ground time" to "${(off-on)/60000} min")
    if (std != null && target != null) result.add("Expected departure delay" to "${maxOf(0L,(target-std)/60000)} min")
    return result
}
@Composable
private fun SavedLiveSummary(f: SavedFlight) {
    LiveSummary(f.taskType,f.sta,f.std,f.flightDate,f.departureDate,f.eta,f.etaDate,f.etd,f.etdDate,f.mgt,f.manualEtd,f.timings)
}
@Composable
private fun LiveSummary(type: String, sta: String, std: String, arrDate: String, depDate: String, eta: String, etaDate: String, etd: String, etdDate: String, mgt: String, manual: Boolean, times: Map<String,String>, alerts: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ramp_kpi", 0) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while(true) { now = System.currentTimeMillis(); delay(1000) } }
    val ended = validClock(times["Task End"])
    val departed = validClock(times["Off Block"])
    val arrived = validClock(times["On Block"])
    val bagKeys = listOf("BY First Bag", "BY Last Bag", "BT First Bag", "BT Last Bag")
    val bagsDone = bagKeys.all { validClock(times[it]) || times[it] == "N/A" }
    Text("$type • " + when { ended -> "Task Completed"; departed -> "Departed"; validClock(times["Ldng Strtd"]) || validClock(times["Loading Start"]) -> "Loading in progress"; arrived && bagsDone -> "Baggage trips recorded"; validClock(times["Hold Open"]) -> "Offloading / handling"; arrived -> "On Block"; type.endsWith("DEPARTURE") -> "Departure handling"; else -> "Awaiting arrival" })
    val arrivalTarget = departureTargetMillis(etaDate.ifBlank { arrDate }, eta) ?: departureTargetMillis(arrDate, sta)
    if (!type.endsWith("DEPARTURE") && !ended) DepartureCountdownCard(arrivalTarget?.let { uaeFormat(it,"HH:mm") } ?: sta, arrivalTarget?.let { uaeFormat(it,"dd/MM/yyyy") } ?: arrDate, arrived, if (validClock(eta)) "ETA" else "STA")
    val target = effectiveDeparture(type,std,depDate,sta,arrDate,eta,etaDate,mgt,manual,etd,etdDate,times)
    if (!type.endsWith("ARRIVAL")) {
        Text("STD: $std • ETD: ${target?.let { uaeFormat(it,"dd/MM HH:mm") } ?: "—"}")
        DepartureCountdownCard(target?.let { uaeFormat(it,"HH:mm") } ?: std,target?.let { uaeFormat(it,"dd/MM/yyyy") } ?: depDate,departed,if (target != departureTargetMillis(depDate,std)) "ETD" else "STD",alerts)
    }
    val on = eventNear(arrDate,times["On Block"],arrivalTarget)
    if (type.endsWith("TURNAROUND")) {
        val scheduled = departureTargetMillis(depDate,std)
        val plannedArrival = departureTargetMillis(arrDate,sta)
        if (scheduled != null && plannedArrival != null && scheduled >= plannedArrival) Text("Planned ground time: ${(scheduled-plannedArrival)/60000} min")
        Text("Minimum ground time: ${mgt.ifBlank { "Not set" }} min")
        if (scheduled != null && target != null) Text("Expected departure delay: ${maxOf(0L,(target-scheduled)/60000)} min")
        if (on != null) {
            val off = eventNear(depDate,times["Off Block"],target)
            if (target != null && target >= on) Text("Estimated ground time: ${(target-on)/60000} min")
            if (off != null && off >= on) Text("Actual ground time: ${(off-on)/60000} min")
            else if (!ended) Text("Live ground time: ${maxOf(0L,(now-on)/60000)} min")
        }
    }
    if (type == "ARRIVAL" || type == "TURNAROUND") {
        val chocks = eventNear(arrDate,times["Chocks On"],on ?: arrivalTarget)
        if (chocks != null) {
            bagKeys.forEach { key ->
                val stamp = times[key]
                val event = eventNear(arrDate,stamp,chocks)
                val elapsed = if (event != null) (event-chocks)/60000 else (now-chocks)/60000
                val limit = prefs.getString(key, "")?.toLongOrNull()?.takeIf { it > 0 }
                val label = when { stamp == "N/A" -> "N/A"; elapsed < 0 -> "Check timing"; event != null -> "$elapsed min"; ended -> "Not recorded"; else -> "$elapsed min • Pending" }
                val color = when { stamp == "N/A" || limit == null || elapsed < 0 || (ended && event == null) -> Color.DarkGray; elapsed > limit -> Color(0xFFB91C1C); event == null && elapsed >= limit-5 -> Color(0xFFB45309); else -> Color(0xFF087A2F) }
                Text("$key: $label",color=color)
            }
        }
    }
}
@Composable
private fun BaggageKpiSettings() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ramp_kpi",0) }
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = !open }) { Text("Baggage KPI Settings") }
    if (open) {
        Text("Enter approved KPI limits in minutes. Blank = no KPI threshold.")
        listOf("BY First Bag", "BY Last Bag", "BT First Bag", "BT Last Bag").forEach { key ->
            var value by remember(key) { mutableStateOf(prefs.getString(key, "") ?: "") }
            OutlinedTextField(value,{ if(it.all(Char::isDigit) && it.length <= 4) { value=it; prefs.edit().putString(key,it).apply() } },label={Text(key)},modifier=Modifier.fillMaxWidth())
        }
    }
}

// Persistent, per-draft departure reminders. All timestamps use UAE local time.
private object RampAlerts {
    private const val CHANNEL = "ramp_departure_alerts_v2"
    private val offsets = listOf(15, 10, 5, 0)
    private fun settings(c: Context) = c.getSharedPreferences("ramp_alert_settings", 0)
    fun enabled(c: Context, n: Int) = settings(c).getBoolean("D$n", true)
    fun set(c: Context, n: Int, value: Boolean) { settings(c).edit().putBoolean("D$n", value).commit(); sync(c) }
    fun finalized(c: Context, id: String): Boolean {
        if (id.isBlank()) return false
        val a = runCatching { JSONArray(c.getSharedPreferences("ramp_history",0).getString("flights","[]") ?: "[]") }.getOrDefault(JSONArray())
        return (0 until a.length()).any { a.optJSONObject(it)?.optString("draftId") == id }
    }
    private fun draft(c: Context, id: String): JSONObject? = runCatching {
        if (id.startsWith("saved-")) return savedActive(c).firstOrNull { it.optString("id") == id }
        JSONObject(c.getSharedPreferences("ramp_active_drafts_v2",0).getString(id,null) ?: return null)
    }.getOrNull()
    private fun savedActive(c: Context): List<JSONObject> {
        val a = runCatching { JSONArray(c.getSharedPreferences("ramp_history",0).getString("flights","[]") ?: "[]") }.getOrDefault(JSONArray())
        return (0 until a.length()).mapNotNull { index ->
            val f = a.optJSONObject(index) ?: return@mapNotNull null
            val times = f.optJSONObject("timings") ?: JSONObject()
            if (f.optString("flightNo").isBlank() || validClock(times.optString("Task End"))) return@mapNotNull null
            val identity = f.optString("draftId").ifBlank { UUID.nameUUIDFromBytes((f.optString("date") + "|" + f.optString("flightNo") + "|" + f.optString("taskType")).toByteArray(Charsets.UTF_8)).toString() }
            JSONObject().put("id", "saved-$identity").put("type", f.optString("taskType", "TURNAROUND"))
                .put("flight", f.optString("flightNo")).put("departure", f.optString("departureFlightNo"))
                .put("stand", f.optString("stand")).put("date", f.optString("flightDate").ifBlank { f.optString("date").take(10) })
                .put("departureDate", f.optString("departureDate").ifBlank { f.optString("flightDate").ifBlank { f.optString("date").take(10) } })
                .put("alerts", f.optBoolean("alerts", true)).put("manualEtd", f.optBoolean("manualEtd", f.optString("etd").isNotBlank()))
                .apply {
                    listOf("std","sta","etd","etdDate","eta","etaDate","mgt").forEach { put(it,f.optString(it)) }
                    put("stamps", JSONArray().apply { times.keys().forEach { k -> put(JSONObject().put("name",k).put("time",times.optString(k))) } })
                }
        }
    }
    private fun target(c: Context, o: JSONObject, requireAlerts: Boolean = true): Long? {
        val type = o.optString("type")
        if (!type.endsWith("DEPARTURE") && !type.endsWith("TURNAROUND")) return null
        if ((requireAlerts && !o.optBoolean("alerts",true)) || o.optString("flight").isBlank() || finalized(c,o.optString("id"))) return null
        val a = o.optJSONArray("stamps") ?: return null
        if (a.length() == 0) return null
        val times = (0 until a.length()).mapNotNull { a.optJSONObject(it) }.associate { it.optString("name") to it.optString("time") }
        if (validClock(times["Off Block"])) return null
        val date = o.optString("date")
        return effectiveDeparture(type,o.optString("std"),if(type.endsWith("TURNAROUND")) o.optString("departureDate") else date,o.optString("sta"),date,o.optString("eta"),o.optString("etaDate"),o.optString("mgt"),o.optBoolean("manualEtd"),o.optString("etd"),o.optString("etdDate"),times)
    }
    private fun pending(c: Context, id: String, n: Int, target: Long): android.app.PendingIntent {
        val i = Intent(c, RampAlertReceiver::class.java).apply {
            data = android.net.Uri.parse("ramp-alert://departure/$id/$n")
            putExtra("id",id); putExtra("offset",n); putExtra("target",target)
        }
        return android.app.PendingIntent.getBroadcast(c,0,i,android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
    }
    fun sync(c: Context) {
        val am = c.getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val ledger = c.getSharedPreferences("ramp_alarm_ledger",0)
        val old = ledger.getStringSet("scheduled",emptySet())?.toSet() ?: emptySet()
        val next = mutableSetOf<String>()
        val now = System.currentTimeMillis()
        for (o in active(c)) {
            val id = o.optString("id")
            val t = target(c,o) ?: continue
            for (n in offsets) {
                if (!enabled(c,n)) continue
                val at = t - n * 60000L
                if (at <= now) continue
                val key = "$id|$n|$t"
                next.add(key)
                // Re-register future alarms: persisted ledger does not prove Android still holds them.
                val p = pending(c,id,n,t)
                try {
                    if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP,at,p)
                    else am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP,at,p)
                } catch (_: SecurityException) { am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP,at,p) }
            }
        }
        val identities = next.map { it.substringBeforeLast('|') }.toSet()
        for (key in old - next) {
            if (key.substringBeforeLast('|') in identities) continue
            val p = key.split('|'); if(p.size != 3) continue
            val n = p[1].toIntOrNull() ?: continue
            am.cancel(pending(c,p[0],n,0L))
        }
        ledger.edit().putStringSet("scheduled",next).commit()
        runCatching { refreshLive(c) }.onFailure { android.util.Log.e("Ramp360", "Live notification refresh failed", it) }
        runCatching { RampHomeWidget.refresh(c) }.onFailure { android.util.Log.e("Ramp360", "Widget refresh failed", it) }
    }
    fun active(c: Context): List<JSONObject> = c.getSharedPreferences("ramp_active_drafts_v2",0).all.keys.mapNotNull { draft(c,it) }.filter { o ->
        o.optString("flight").isNotBlank() && !finalized(c,o.optString("id"))
    } + savedActive(c)
    fun liveTarget(c: Context,o: JSONObject): Long? = target(c,o,false)
    fun alertChannel(c: Context): String {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        nm.createNotificationChannel(android.app.NotificationChannel(CHANNEL,"Departure alerts",android.app.NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true); setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION), android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build()) })
        return CHANNEL
    }
    fun liveEnabled(c: Context) = settings(c).getBoolean("live_countdown",false)
    fun setLive(c: Context,value: Boolean) { settings(c).edit().putBoolean("live_countdown",value).commit(); sync(c) }
    private fun refreshLive(c: Context) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val prefs = c.getSharedPreferences("ramp_live_notifications",0)
        val old = prefs.getStringSet("ids",emptySet())?.toSet() ?: emptySet()
        val next = mutableSetOf<String>()
        nm.createNotificationChannel(android.app.NotificationChannel("ramp_live_countdown","Live departure countdown",android.app.NotificationManager.IMPORTANCE_LOW).apply { setSound(null,null); enableVibration(false) })
        if (liveEnabled(c) && (android.os.Build.VERSION.SDK_INT < 33 || c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") == android.content.pm.PackageManager.PERMISSION_GRANTED)) {
            for (o in active(c)) {
                val t = liveTarget(c,o) ?: continue
                val id = o.optString("id")
                val flight = o.optString("departure").ifBlank { o.optString("flight") }
                val intent = Intent(c,MainActivity::class.java).apply { data = android.net.Uri.parse("ramp-live://flight/$id"); if (!id.startsWith("saved-")) putExtra("ramp_open_draft",id); flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP }
                val pi = android.app.PendingIntent.getActivity(c,0,intent,android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
                val n = android.app.Notification.Builder(c,"ramp_live_countdown").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("$flight • Stand ${o.optString("stand")}").setContentText("Departure target ${uaeFormat(t,"HH:mm")} UAE • countdown / overdue").setWhen(t).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true).setOngoing(true).setOnlyAlertOnce(true).setVisibility(android.app.Notification.VISIBILITY_PRIVATE).setContentIntent(pi).build()
                runCatching { nm.notify("ramp-live-$id",701,n) }.onSuccess { next.add(id) }
            }
        }
        (old-next).forEach { nm.cancel("ramp-live-$it",701) }
        prefs.edit().putStringSet("ids",next).apply()
    }
    fun rebuild(c: Context) {
        c.getSharedPreferences("ramp_alarm_ledger",0).edit().clear().commit()
        sync(c)
    }
    fun deliver(c: Context, i: Intent) {
        val id = i.getStringExtra("id") ?: return
        val n = i.getIntExtra("offset",-1)
        val t = i.getLongExtra("target",0L)
        val o = draft(c,id) ?: return
        if (n !in offsets || !enabled(c,n) || target(c,o) != t) return
        val now = System.currentTimeMillis()
        val at = t - n * 60000L
        // Suppress obsolete alerts when Android delays an inexact alarm.
        if (now < at || now - at >= 300000L) return
        if (android.os.Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(android.app.NotificationChannel(CHANNEL,"Departure alerts",android.app.NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true); setSound(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION), android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION).build()) })
        }
        val open = Intent(c,MainActivity::class.java).apply {
            data = android.net.Uri.parse("ramp-open://flight/$id")
            if (!id.startsWith("saved-")) putExtra("ramp_open_draft",id)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val p = android.app.PendingIntent.getActivity(c,0,open,android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val flight = o.optString("departure").ifBlank { o.optString("flight") }
        val body = "$flight • Stand ${o.optString("stand")} • Departure ${uaeFormat(t,"HH:mm")}" 
        val title = if(n == 0) "D-0: Departure time reached" else "D-$n: $n minutes to departure"
        val builder = if(android.os.Build.VERSION.SDK_INT >= 26) android.app.Notification.Builder(c,CHANNEL) else android.app.Notification.Builder(c)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(title).setContentText(body).setStyle(android.app.Notification.BigTextStyle().bigText(body)).setContentIntent(p).setAutoCancel(true).setDefaults(android.app.Notification.DEFAULT_ALL).setPriority(android.app.Notification.PRIORITY_HIGH).build()
        nm.notify("$id-$n",n,notification)
        sync(c)
    }
}

class RampAlertReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED || intent.action == "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED") RampAlerts.rebuild(context)
        else RampAlerts.deliver(context,intent)
    }
}

@Composable
private fun DepartureAlertSettings() {
    val c = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { RampAlerts.rebuild(c) }
    OutlinedButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) { Text("Departure Alert Settings") }
    if (expanded) {
        if (android.os.Build.VERSION.SDK_INT >= 33) OutlinedButton(onClick = { permission.launch("android.permission.POST_NOTIFICATIONS") }) { Text("Allow notifications") }
        if (android.os.Build.VERSION.SDK_INT >= 31) OutlinedButton(onClick = {
            runCatching { c.startActivity(Intent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM",android.net.Uri.parse("package:${c.packageName}"))) }
        }) { Text("Allow precise alarms") }
        listOf(15,10,5,0).forEach { n ->
            var checked by remember(n) { mutableStateOf(RampAlerts.enabled(c,n)) }
            Row(verticalAlignment = Alignment.CenterVertically) { Switch(checked,{ checked = it; RampAlerts.set(c,n,it) }); Text("D-$n notification") }
        }
        var live by remember { mutableStateOf(RampAlerts.liveEnabled(c)) }
        Row(verticalAlignment = Alignment.CenterVertically) { Switch(live,{ live = it; RampAlerts.setLive(c,it) }); Text("Live departure countdown") }
        OutlinedButton(onClick = {
            val channel = RampAlerts.alertChannel(c)
            runCatching { c.startActivity(Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,c.packageName).putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,channel)) }
        }) { Text("Notification sound & vibration") }
        OutlinedButton(onClick = {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            val channel = RampAlerts.alertChannel(c)
            if (android.os.Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                permission.launch("android.permission.POST_NOTIFICATIONS")
            } else {
                val test = android.app.Notification.Builder(c, channel).setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Ramp360 test alert").setContentText("Notification sound test").setAutoCancel(true).build()
                nm.notify("ramp-test", 702, test)
            }
        }) { Text("Test notification sound") }
        Text("Choose sound, silent mode and vibration in Android notification settings. Options depend on your phone.")
        Text("Allow notifications and precise alarms for timely alerts. Android battery restrictions may delay alerts.")
    }
}


private data class BaggageTrip(val time: String, val trolley: Int = 0, val container: Int = 0)
private fun clockMinutes(t: String?): Int? {
    val p = t?.split(":") ?: return null
    val h = p.getOrNull(0)?.toIntOrNull() ?: return null
    val m = p.getOrNull(1)?.toIntOrNull() ?: return null
    return if (p.size == 2 && h in 0..23 && m in 0..59) h * 60 + m else null
}
private fun tripElapsed(chocks: String?, time: String): Int? {
    val a = clockMinutes(chocks) ?: return null
    val b = clockMinutes(time) ?: return null
    return (b - a + 1440) % 1440
}
private fun readTrips(counts: Map<String,String>, kind: String): List<BaggageTrip> = runCatching {
    val a = JSONArray(counts["trip_$kind"] ?: "[]")
    (0 until a.length()).map { i -> a.getJSONObject(i).let { BaggageTrip(it.getString("time"), it.optInt("trolley"), it.optInt("container")) } }
}.getOrDefault(emptyList())
private fun encodeTrips(trips: List<BaggageTrip>): String = JSONArray().apply {
    trips.forEach { put(JSONObject().put("time",it.time).put("trolley",it.trolley).put("container",it.container)) }
}.toString()
private fun tripReport(f: SavedFlight): List<Pair<String,String>> = buildList {
    if (f.taskType == "ARRIVAL" || f.taskType == "TURNAROUND") {
        for (kind in listOf("BY","BT")) {
            val trips = readTrips(f.bagCounts,kind)
            val chocks = f.timings["Chocks On"]
            trips.forEachIndexed { i,t -> add("$kind Trip ${i+1} • ${t.time} • ${tripElapsed(chocks,t.time)?.let { "$it min" } ?: "—"}" to "T:${t.trolley} C:${t.container}") }
            if (f.bagCounts.containsKey("trip_$kind")) {
                add("$kind Delivery status" to (f.bagCounts["status_$kind"] ?: "Open"))
                add("$kind Total trips" to trips.size.toString())
                add("$kind Total trolleys / containers" to "${trips.sumOf { it.trolley }} / ${trips.sumOf { it.container }}")
                val durations = trips.mapNotNull { tripElapsed(chocks,it.time) }
                add("$kind First / latest trip (min)" to "${durations.minOrNull() ?: "—"} / ${durations.maxOrNull() ?: "—"}")
            }
        }
    }
}
@Composable
private fun BaggageTripCard(kind: String, trips: List<BaggageTrip>, chocks: String?, status: String, onStatus: (String) -> Unit, onChange: (List<BaggageTrip>) -> Unit) {
    val context = LocalContext.current
    val accent = if (kind == "BY") Color(0xFF1565C0) else Color(0xFF087A2F)
    var expanded by remember { mutableStateOf(true) }
    var deleted by remember { mutableStateOf<Pair<Int,BaggageTrip>?>(null) }
    val d = trips.mapNotNull { tripElapsed(chocks,it.time) }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = accent.copy(alpha = 0.07f))) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$kind Baggage Delivery", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = accent)
                Text(status, color = accent)
            }
            Text("First: ${d.minOrNull()?.let { "$it min" } ?: "—"} | ${if(status == "Completed") "Last" else "Latest"}: ${d.maxOrNull()?.let { "$it min" } ?: "—"}")
            TextButton(onClick = { expanded = !expanded }) { Text("${if(expanded) "▼" else "▶"} ${trips.size} trips • ${trips.sumOf { it.trolley }} T • ${trips.sumOf { it.container }} C") }
            if (clockMinutes(chocks) == null && status != "N/A") Text("Record Chocks On to calculate elapsed time.", color = Color(0xFFB45309))
            if (d.any { it > 720 }) Text("Check timing: possible incorrect day or clock.", color = Color(0xFFB45309))
            if (expanded) trips.forEachIndexed { index, trip ->
                val elapsed = tripElapsed(chocks,trip.time)
                val last = status == "Completed" && elapsed != null && elapsed == d.maxOrNull()
                Text("Trip ${index+1}${if(last) " • LAST" else ""} • ${elapsed?.let { "$it min" } ?: "—"}", fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        val m = clockMinutes(trip.time) ?: 0
                        TimePickerDialog(context, { _, h, min -> onChange(trips.mapIndexed { i,t -> if(i == index) t.copy(time = String.format(Locale.US,"%02d:%02d",h,min)) else t }) },m/60,m%60,true).show()
                    }) { Text("${trip.time}  Edit") }
                    if(status == "Open") TextButton(onClick = { deleted = index to trip; onChange(trips.filterIndexed { i,_ -> i != index }) }) { Text("Delete") }
                }
                if(index > 0) Text("Gap: ${tripElapsed(trips[index-1].time,trip.time)?.let { "$it min" } ?: "—"}")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Trolleys", Modifier.weight(1f)); TextButton(onClick={onChange(trips.mapIndexed { i,t -> if(i==index) t.copy(trolley=(t.trolley-1).coerceAtLeast(0)) else t })}) { Text("−") }; Text(trip.trolley.toString()); TextButton(onClick={onChange(trips.mapIndexed { i,t -> if(i==index) t.copy(trolley=(t.trolley+1).coerceAtMost(999)) else t })}) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Containers", Modifier.weight(1f)); TextButton(onClick={onChange(trips.mapIndexed { i,t -> if(i==index) t.copy(container=(t.container-1).coerceAtLeast(0)) else t })}) { Text("−") }; Text(trip.container.toString()); TextButton(onClick={onChange(trips.mapIndexed { i,t -> if(i==index) t.copy(container=(t.container+1).coerceAtMost(999)) else t })}) { Text("+") }
                }
                HorizontalDivider()
            }
            if(status == "Open") {
                deleted?.let { (i,t) -> TextButton(onClick = { onChange(trips.toMutableList().apply { add(i.coerceAtMost(size),t) }); deleted = null }) { Text("Undo delete") } }
                Button(onClick={onChange(trips + BaggageTrip(uaeFormat(System.currentTimeMillis(),"HH:mm"))); expanded = true}, colors=ButtonDefaults.buttonColors(containerColor=accent)) { Text("+ Add $kind Trip") }
                if(trips.isNotEmpty()) OutlinedButton(onClick={deleted=null; onStatus("Completed")}) { Text("Delivery Completed") }
                else OutlinedButton(onClick={deleted=null; onStatus("N/A")}) { Text("No $kind baggage") }
            } else OutlinedButton(onClick={onStatus("Open")}) { Text("Reopen Delivery") }
        }
    }
}



@Composable
private fun RampSmartTools() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ramp_tools_v22", 0) }
    var tool by remember { mutableStateOf("") }
    var records by remember { mutableStateOf(prefs.getString("records", "[]") ?: "[]") }
    var reference by remember { mutableStateOf("") }
    var details by remember { mutableStateOf("") }
    var start by remember { mutableStateOf("") }
    var end by remember { mutableStateOf("") }
    val labels = listOf("GSE Breakdown", "Manpower", "Delay Remarks", "Shift Handover", "Time Calculator")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.chunked(2).forEach { pair -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pair.forEach { label -> ElevatedCard(onClick = { tool = label; reference = ""; details = ""; start = ""; end = "" }, modifier = Modifier.weight(1f)) { Box(Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(12.dp), contentAlignment = Alignment.Center) { Text(label, fontWeight = FontWeight.Bold) } } }; if (pair.size == 1) Spacer(Modifier.weight(1f)) } }
    }
    if (tool.isNotBlank()) {
        val calculator = tool == "Time Calculator"
        val entries = runCatching { JSONArray(records) }.getOrElse { JSONArray() }
        val a = clockMinutes(start); val b = clockMinutes(end)
        AlertDialog(onDismissRequest = { tool = "" }, title = { Text(tool) }, text = {
            LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!calculator) {
                    item { OutlinedTextField(reference, { reference = it }, label = { Text(if (tool == "GSE Breakdown") "Equipment / Flight reference" else "Flight / Shift reference") }, singleLine = true) }
                    item { OutlinedTextField(details, { details = it }, label = { Text(when (tool) { "Manpower" -> "Staff / Operators / Loaders"; "Delay Remarks" -> "Reason / Duration"; "GSE Breakdown" -> "Breakdown / Replacement details"; else -> "Pending tasks / Remarks" }) }) }
                }
                if (calculator || tool == "GSE Breakdown") {
                    item { OutlinedTextField(start, { start = it }, label = { Text("Start HH:mm") }, singleLine = true) }
                    item { OutlinedTextField(end, { end = it }, label = { Text("End HH:mm") }, singleLine = true) }
                    if (a != null && b != null) item { val minutes = (b - a + 1440) % 1440; Text("Duration: ${minutes / 60} hr ${minutes % 60} min (next day if earlier)") }
                }
                if (!calculator) {
                    item { Text("Saved local records", fontWeight = FontWeight.Bold) }
                    items((0 until entries.length()).reversed().filter { entries.optJSONObject(it)?.optString("tool") == tool }) { i ->
                        val row = entries.getJSONObject(i)
                        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(8.dp)) { Text(row.optString("date")); Text(row.optString("reference")); Text(row.optString("details")); Text(row.optString("times")) } }
                    }
                }
            }
        }, confirmButton = { TextButton(enabled = calculator || (details.isNotBlank() && (start.isBlank() || a != null) && (end.isBlank() || b != null)), onClick = {
            if (!calculator) {
                entries.put(JSONObject().put("tool", tool).put("reference", reference).put("details", details).put("times", "$start – $end").put("date", uaeFormat(System.currentTimeMillis(), "dd/MM/yyyy HH:mm")))
                val value = entries.toString()
                if (prefs.edit().putString("records", value).commit()) { records = value; tool = "" } else Toast.makeText(context, "Save failed", Toast.LENGTH_SHORT).show()
            } else tool = ""
        }) { Text(if (calculator) "Close" else "Save") } }, dismissButton = { TextButton(onClick = { tool = "" }) { Text("Cancel") } })
    }
}



@Composable
private fun RampRecovery(onRestored: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("ramp_recovery", 0)
    var open by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("Recently Deleted") }
    if (open) {
        val bin = remember(refresh) { JSONArray(prefs.getString("records", "[]") ?: "[]") }
        AlertDialog(onDismissRequest = { open = false }, title = { Text("Recently Deleted") }, text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                if (bin.length() == 0) item { Text("No deleted flights") }
                items((0 until bin.length()).reversed().toList()) { i ->
                    val f = bin.getJSONObject(i)
                    Text(f.optString("flightNo") + " • " + f.optString("flightDate"))
                    TextButton(onClick = {
                        val hp = context.getSharedPreferences("ramp_history", 0)
                        val h = JSONArray(hp.getString("flights", "[]") ?: "[]")
                        if ((0 until h.length()).none { h.getJSONObject(it).toString() == f.toString() }) h.put(f)
                        if (hp.edit().putString("flights", h.toString()).commit()) {
                            bin.remove(i); prefs.edit().putString("records", bin.toString()).commit(); refresh++; RampAlerts.sync(context); onRestored()
                        }
                    }) { Text("Restore flight") }
                }
            }
        }, confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } })
    }
}

@Composable
private fun RampAdvancedReports(flights: List<SavedFlight>, stdVariance: (SavedFlight) -> Long?, etdVariance: (SavedFlight) -> Long?) {
    val context = LocalContext.current
    var period by remember { mutableStateOf("Monthly") }
    var customFrom by remember { mutableStateOf("") }
    var customTo by remember { mutableStateOf("") }
    var open by remember { mutableStateOf(false) }
    val zone = TimeZone.getTimeZone("Asia/Dubai")
    val now = Calendar.getInstance(zone)
    val start = (now.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        when (period) {
            "Weekly" -> add(Calendar.DAY_OF_MONTH, -((get(Calendar.DAY_OF_WEEK) + 5) % 7))
            "Monthly" -> set(Calendar.DAY_OF_MONTH, 1)
            "Yearly" -> set(Calendar.DAY_OF_YEAR, 1)
        }
    }
    val fmt = SimpleDateFormat("dd/MM/yyyy", Locale.US).apply { timeZone = zone; isLenient = false }
    val end = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_MONTH, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
    fun parseCustom(value: String): Long? = runCatching { if (!Regex("[0-9]{2}/[0-9]{2}/[0-9]{4}").matches(value)) null else fmt.parse(value)?.time }.getOrNull()
    val from = if (period == "Custom") parseCustom(customFrom) else start.timeInMillis
    val to = if (period == "Custom") parseCustom(customTo)?.plus(86400000L) else end.timeInMillis
    val validRange = from != null && to != null && from < to
    fun included(date: String): Boolean = runCatching { val t = fmt.parse(date.take(10))!!.time; validRange && t >= (from ?: Long.MAX_VALUE) && t < (to ?: Long.MIN_VALUE) }.getOrDefault(false)
    val selected = flights.filter { included(it.flightDate.ifBlank { it.date }) }
    val tools = JSONArray(context.getSharedPreferences("ramp_tools_v22", 0).getString("records", "[]") ?: "[]")
    val toolRows = (0 until tools.length()).mapNotNull { tools.optJSONObject(it) }.filter { included(it.optString("date")) }
    val std = selected.mapNotNull(stdVariance); val etd = selected.mapNotNull(etdVariance)
    val departureCount = selected.count { it.taskType.endsWith("DEPARTURE") || it.taskType.endsWith("TURNAROUND") }
    val dailyCounts = selected.groupingBy { it.flightDate.ifBlank { it.date }.take(10) }.eachCount().entries.sortedBy { parseCustom(it.key) ?: Long.MAX_VALUE }
    val maxDaily = dailyCounts.maxOfOrNull { it.value } ?: 1
    fun average(values: List<Int>): String = if (values.isEmpty()) "N/A" else String.format(Locale.US, "%.1f min", values.average())
    val lines = buildList<String> {
        add(if (period == "Custom") "Custom report • $customFrom to $customTo (UAE)" else "$period report • ${fmt.format(start.time)} to ${fmt.format(now.time)} (UAE)")
        add("Saved task records: ${selected.size}")
        selected.groupingBy { it.taskType }.eachCount().toSortedMap().forEach { (k,v) -> add("$k: $v") }
        add("STD at or before schedule: ${std.count { it <= 0 }} / ${std.size} measured")
        add("ETD at or before target: ${etd.count { it <= 0 }} / ${etd.size} measured")
        add("Departure records: $departureCount; STD unavailable: ${departureCount - std.size}; ETD unavailable: ${departureCount - etd.size}")
        add("STD early / exact / late: ${std.count { it < 0 }} / ${std.count { it == 0L }} / ${std.count { it > 0 }}")
        add("Average positive STD delay: ${if (std.none { it > 0 }) "N/A" else String.format(Locale.US, "%.1f min", std.filter { it > 0 }.average())}")
        add("D-15 recorded pieces: ${selected.sumOf { f -> f.d15Entries.sumOf { it.pieces.toIntOrNull() ?: 0 } }}")
        add("Clock-only variance; not official OTP KPI. Report dates use flight date, not departure date.")
        for (kind in listOf("BY", "BT")) {
            val trips = selected.flatMap { readTrips(it.bagCounts, kind) }
            add("$kind trips: ${trips.size}; trolleys: ${trips.sumOf { it.trolley }}; containers: ${trips.sumOf { it.container }}")
            val elapsed = selected.flatMap { f -> readTrips(f.bagCounts, kind).mapNotNull { tripElapsed(f.timings["Chocks On"], it.time) } }
            val perFlight = selected.map { f -> readTrips(f.bagCounts, kind).mapNotNull { tripElapsed(f.timings["Chocks On"], it.time) } }.filter { it.isNotEmpty() }
            add("$kind average first trip: ${average(perFlight.map { it.minOrNull()!! })}; latest trip: ${average(perFlight.map { it.maxOrNull()!! })} (${perFlight.size} measured flights)")
            add("$kind average trip elapsed: ${if (elapsed.isEmpty()) "N/A" else String.format(Locale.US, "%.1f min", elapsed.average())}")
        }
        for (label in listOf("GSE Breakdown", "Manpower", "Delay Remarks", "Shift Handover")) {
            val rows = toolRows.filter { it.optString("tool") == label }; add("$label: ${rows.size}")
            rows.forEach { add(it.optString("date") + " | " + it.optString("reference") + " | " + it.optString("details") + " | " + it.optString("times")) }
        }
    }
    fun csvCell(v: String): String {
        val safe = if (v.trimStart().firstOrNull() in listOf('=', '+', '-', '@')) "'" + v else v
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        if (uri != null) {
            val ok = runCatching { context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { w ->
                w.appendLine("Type,Flight,Departure flight,Date,Stand,STD variance minutes,ETD variance minutes,BY trips,BT trips,BY trolleys,BY containers,BT trolleys,BT containers,D15 pieces")
                selected.forEach { f -> w.appendLine(listOf(f.taskType,f.flightNo,f.departureFlightNo,f.flightDate,f.stand,stdVariance(f)?.toString() ?: "",etdVariance(f)?.toString() ?: "",readTrips(f.bagCounts,"BY").size.toString(),readTrips(f.bagCounts,"BT").size.toString(),readTrips(f.bagCounts,"BY").sumOf { it.trolley }.toString(),readTrips(f.bagCounts,"BY").sumOf { it.container }.toString(),readTrips(f.bagCounts,"BT").sumOf { it.trolley }.toString(),readTrips(f.bagCounts,"BT").sumOf { it.container }.toString(),f.d15Entries.sumOf { it.pieces.toIntOrNull() ?: 0 }.toString()).joinToString(",") { csvCell(it) }) }
            } ?: error("Cannot write") }.isSuccess
            Toast.makeText(context, if (ok) "CSV saved" else "Export failed", Toast.LENGTH_LONG).show()
        }
    }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            val ok = runCatching {
                val doc = PdfDocument()
                try {
                    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                    val report = lines + listOf("Daily saved task counts") + dailyCounts.map { "${it.key}: ${it.value}" }
                    val wrapped = report.flatMap { line ->
                        paint.textSize = 11f
                        if (line.isEmpty()) listOf("") else buildList<String> {
                            var remaining = line
                            while (remaining.isNotEmpty()) {
                                val n = paint.breakText(remaining, true, 515f, null).coerceAtLeast(1)
                                add(remaining.take(n)); remaining = remaining.drop(n)
                            }
                        }
                    }
                    wrapped.chunked(38).forEachIndexed { index, rows ->
                        val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, index + 1).create())
                        val c = page.canvas
                        paint.color = AndroidColor.rgb(8, 28, 56); c.drawRect(0f, 0f, 595f, 88f, paint)
                        paint.color = AndroidColor.WHITE; paint.textSize = 23f; c.drawText("RAMP360", 40f, 36f, paint)
                        paint.textSize = 13f; c.drawText("Personal operational performance report", 40f, 61f, paint)
                        paint.color = AndroidColor.BLACK; paint.textSize = 11f
                        rows.forEachIndexed { i, row -> c.drawText(row, 40f, 116f + i * 17f, paint) }
                        paint.textSize = 10f; c.drawText("Page ${index + 1} | Personal records - not official KPI", 40f, 810f, paint)
                        doc.finishPage(page)
                    }
                    context.contentResolver.openOutputStream(uri)?.use { doc.writeTo(it) } ?: error("Cannot write")
                } finally { doc.close() }
            }.isSuccess
            Toast.makeText(context, if (ok) "PDF saved" else "PDF export failed", Toast.LENGTH_LONG).show()
        }
    }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) { Text("Advanced Reports & Performance") }
    if (open) androidx.compose.ui.window.Dialog(onDismissRequest = { open = false }, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) { Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text("Performance Dashboard", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge); TextButton(onClick = { open = false }) { Text("Close") } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("Daily", "Weekly", "Monthly", "Yearly").forEach { label -> FilterChip(selected = period == label, onClick = { period = label }, label = { Text(label, style = MaterialTheme.typography.labelSmall) }) } }
        FilterChip(selected = period == "Custom", onClick = { period = "Custom" }, label = { Text("Custom dates") })
        if (period == "Custom") {
            OutlinedTextField(value = customFrom, onValueChange = { customFrom = it }, label = { Text("From (dd/MM/yyyy)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = customTo, onValueChange = { customTo = it }, label = { Text("To (dd/MM/yyyy)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (!validRange) Text("Enter a valid date range", color = MaterialTheme.colorScheme.error)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(12.dp)) { Text("Saved flights: ${selected.size}", fontWeight = FontWeight.Bold); listOf("ARRIVAL", "DEPARTURE", "TURNAROUND", "FREIGHTER").forEach { kind -> val count = selected.count { if (kind == "FREIGHTER") it.taskType.startsWith(kind) else it.taskType == kind }; Text("$kind: $count"); LinearProgressIndicator(progress = { if (selected.isEmpty()) 0f else count.toFloat() / selected.size }, modifier = Modifier.fillMaxWidth()) } } } }
            item { Text("Daily activity", fontWeight = FontWeight.Bold) }
            items(dailyCounts) { entry ->
                Text("${entry.key}: ${entry.value} records")
                LinearProgressIndicator(progress = { entry.value.toFloat() / maxDaily }, modifier = Modifier.fillMaxWidth())
            }
            items(lines) { line -> Text(line) }
            item { OutlinedButton(enabled = validRange, onClick = { pdf.launch("Ramp360-$period-performance.pdf") }) { Text("Export performance PDF") } }
            item { OutlinedButton(enabled = validRange, onClick = { csv.launch("Ramp360-$period.csv") }) { Text("Export flight CSV") } }
        }
        } }
    }
}

private fun rampBackupKey(password: String, salt: ByteArray): javax.crypto.spec.SecretKeySpec {
    val spec = javax.crypto.spec.PBEKeySpec(password.toCharArray(), salt, 600000, 256)
    return try { javax.crypto.spec.SecretKeySpec(javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES") } finally { spec.clearPassword() }
}
private fun rampEncrypt(raw: String, password: String): String {
    require(password.length >= 8)
    val random = java.security.SecureRandom()
    val salt = ByteArray(16).also { random.nextBytes(it) }
    val iv = ByteArray(12).also { random.nextBytes(it) }
    val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, rampBackupKey(password, salt), javax.crypto.spec.GCMParameterSpec(128, iv))
    fun enc(b: ByteArray) = android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP)
    return JSONObject().put("format", "ramp-encrypted-v1").put("salt", enc(salt)).put("iv", enc(iv)).put("data", enc(cipher.doFinal(raw.toByteArray(Charsets.UTF_8)))).toString()
}
private fun rampDecrypt(raw: String, password: String): String {
    val b = JSONObject(raw); require(b.getString("format") == "ramp-encrypted-v1")
    fun dec(k: String) = android.util.Base64.decode(b.getString(k), android.util.Base64.DEFAULT)
    val salt = dec("salt"); val iv = dec("iv"); require(salt.size == 16 && iv.size == 12)
    val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(javax.crypto.Cipher.DECRYPT_MODE, rampBackupKey(password, salt), javax.crypto.spec.GCMParameterSpec(128, iv))
    return String(cipher.doFinal(dec("data")), Charsets.UTF_8)
}

private fun rampMergeRecords(current: JSONArray, incoming: JSONArray, idKey: String): JSONArray {
    val result = JSONArray(current.toString())
    val ids = mutableSetOf<String>()
    val exact = mutableSetOf<String>()
    for (i in 0 until current.length()) {
        val obj = current.getJSONObject(i)
        obj.optString(idKey, "").takeIf { !obj.isNull(idKey) && it.isNotBlank() }?.let { ids.add(it) }
        exact.add(obj.toString())
    }
    for (i in 0 until incoming.length()) {
        val obj = incoming.getJSONObject(i)
        val id = obj.optString(idKey, "").takeUnless { obj.isNull(idKey) } ?: ""
        if ((id.isBlank() || id !in ids) && obj.toString() !in exact) {
            result.put(obj)
            if (id.isNotBlank()) ids.add(id)
            exact.add(obj.toString())
        }
    }
    return result
}


private fun rampRecordEdit(context: Context, before: JSONObject, after: JSONObject) {
    runCatching {
        val prefs = context.getSharedPreferences("ramp_edit_audit", 0)
        val old = JSONArray(prefs.getString("entries", "[]") ?: "[]")
        val entry = JSONObject().put("at", System.currentTimeMillis()).put("before", before).put("after", after)
        val next = JSONArray().put(entry)
        for (i in 0 until minOf(old.length(), 99)) next.put(old.getJSONObject(i))
        prefs.edit().putString("entries", next.toString()).commit()
    }.onFailure { Toast.makeText(context, "Flight saved; edit log failed", Toast.LENGTH_LONG).show() }
}

@Composable
private fun RampEditHistory() {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text("Flight edit history") }
    if (expanded) {
        val entries = remember { runCatching { JSONArray(context.getSharedPreferences("ramp_edit_audit", 0).getString("entries", "[]") ?: "[]") }.getOrElse { JSONArray() } }
        AlertDialog(onDismissRequest = { expanded = false }, title = { Text("Recent saved-flight edits") }, text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                if (entries.length() == 0) Text("No edits recorded yet")
                for (i in 0 until entries.length()) {
                    val e = entries.getJSONObject(i)
                    val before = e.getJSONObject("before")
                    val after = e.getJSONObject("after")
                    Text(uaeFormat(e.getLong("at"), "dd/MM/yyyy HH:mm") + " • " + after.optString("flightNo"), fontWeight = FontWeight.Bold)
                    val keys = (before.keys().asSequence().toList() + after.keys().asSequence().toList()).distinct()
                    keys.filter { before.optString(it) != after.optString(it) }.forEach { key ->
                        Text("$key: ${before.optString(key)} → ${after.optString(key)}")
                    }
                    HorizontalDivider()
                }
            }
        }, confirmButton = { TextButton(onClick = { expanded = false }) { Text("Close") } })
    }
}

private fun rampRecoverySnapshot(context: Context): String {
    val drafts = JSONObject()
    context.getSharedPreferences("ramp_active_drafts_v2", 0).all.forEach { (k,v) -> if (v is String) drafts.put(k, JSONObject(v)) }
    return JSONObject().put("format", "ramp-backup-v1")
        .put("history", JSONArray(context.getSharedPreferences("ramp_history", 0).getString("flights", "[]") ?: "[]"))
        .put("drafts", drafts)
        .put("tools", JSONArray(context.getSharedPreferences("ramp_tools_v22", 0).getString("records", "[]") ?: "[]"))
        .put("recovery", JSONArray(context.getSharedPreferences("ramp_recovery", 0).getString("records", "[]") ?: "[]"))
        .put("templates", JSONArray(context.getSharedPreferences("ramp_templates_v1", 0).getString("items", "[]") ?: "[]"))
        .put("editHistory", JSONArray(context.getSharedPreferences("ramp_edit_audit", 0).getString("entries", "[]") ?: "[]")).toString()
}

@Composable
private fun RampLocalBackup() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ramp_local_recovery", 0) }
    var status by remember { mutableStateOf(prefs.getString("last", "Never") ?: "Never") }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            val ok = runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(File(context.noBackupFilesDir, "ramp-recovery.json").readBytes()) } ?: error("Cannot write") }.isSuccess
            Toast.makeText(context, if (ok) "Recovery copy exported" else "Export failed", Toast.LENGTH_LONG).show()
        }
    }
    var automatic by remember { mutableStateOf(prefs.getBoolean("automatic", false)) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Daily local recovery backup", modifier = Modifier.weight(1f))
        Switch(checked = automatic, onCheckedChange = { enabled ->
            automatic = enabled
            prefs.edit().putBoolean("automatic", enabled).apply()
            val manager = androidx.work.WorkManager.getInstance(context)
            if (enabled) {
                val request = androidx.work.PeriodicWorkRequest.Builder(RampBackupWorker::class.java, 24, java.util.concurrent.TimeUnit.HOURS).build()
                manager.enqueueUniquePeriodicWork("ramp_daily_recovery", androidx.work.ExistingPeriodicWorkPolicy.KEEP, request)
            } else manager.cancelUniqueWork("ramp_daily_recovery")
        })
    }
    LaunchedEffect(Unit) { while (true) { status = prefs.getString("last", "Never") ?: "Never"; delay(2000) } }
    Text("Daily backup timing is approximate. Local copy is unencrypted and does not survive uninstall.")
    Text("Local recovery snapshot: $status")
    OutlinedButton(onClick = {
        val ok = runCatching {
            val file = android.util.AtomicFile(File(context.noBackupFilesDir, "ramp-recovery.json"))
            val bytes = rampRecoverySnapshot(context).toByteArray(Charsets.UTF_8)
            val stream = file.startWrite()
            try { stream.write(bytes); file.finishWrite(stream) } catch (e: Exception) { file.failWrite(stream); throw e }
        }.isSuccess
        if (ok) { status = uaeFormat(System.currentTimeMillis(), "dd/MM/yyyy HH:mm"); prefs.edit().putString("last", status).apply() }
        Toast.makeText(context, if (ok) "Local recovery saved" else "Recovery failed", Toast.LENGTH_LONG).show()
    }, modifier = Modifier.fillMaxWidth()) { Text("Create local recovery copy") }
    OutlinedButton(enabled = File(context.noBackupFilesDir, "ramp-recovery.json").exists(), onClick = { export.launch("Ramp360-recovery.json") }, modifier = Modifier.fillMaxWidth()) { Text("Export local copy (unencrypted)") }
}

class RampHomeWidget : android.appwidget.AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: android.appwidget.AppWidgetManager, ids: IntArray) { render(context,manager,ids) }
    companion object {
        fun refresh(c: Context) {
            val m = android.appwidget.AppWidgetManager.getInstance(c)
            render(c,m,m.getAppWidgetIds(android.content.ComponentName(c,RampHomeWidget::class.java)))
        }
        private fun render(c: Context,m: android.appwidget.AppWidgetManager,ids: IntArray) {
            val flights = RampAlerts.active(c)
            val now = System.currentTimeMillis()
            val chosen = flights.minByOrNull { RampAlerts.liveTarget(c,it)?.let { t -> if(t >= now) t-now else Long.MAX_VALUE/2 + (now-t).coerceAtMost(Long.MAX_VALUE/4) } ?: Long.MAX_VALUE }
            val target = chosen?.let { RampAlerts.liveTarget(c,it) }
            ids.forEach { id ->
                val v = android.widget.RemoteViews(c.packageName,R.layout.ramp_widget)
                v.setTextViewText(R.id.ramp_widget_summary,"Active flights: ${flights.size}")
                v.setTextViewText(R.id.ramp_widget_flight,chosen?.let { "${it.optString("departure").ifBlank { it.optString("flight") }} • Stand ${it.optString("stand")} • ${it.optString("type")}" } ?: "No active flights")
                v.setTextViewText(R.id.ramp_widget_target,target?.let { "Departure target ${uaeFormat(it,"HH:mm")} UAE" } ?: "No departure target")
                v.setViewVisibility(R.id.ramp_widget_timer,if(target != null) android.view.View.VISIBLE else android.view.View.GONE)
                if(target != null) { v.setChronometer(R.id.ramp_widget_timer,android.os.SystemClock.elapsedRealtime()+target-now,null,true); v.setChronometerCountDown(R.id.ramp_widget_timer,true) }
                val intent = Intent(c,MainActivity::class.java).apply { flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP }
                val pi = android.app.PendingIntent.getActivity(c,0,intent,android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
                v.setOnClickPendingIntent(R.id.ramp_widget_open,pi)
                m.updateAppWidget(id,v)
            }
        }
    }
}


private fun rampRestoreExtras(context: Context, backup: JSONObject, merge: Boolean) {
    listOf(Triple("templates", "ramp_templates_v1", "items"), Triple("editHistory", "ramp_edit_audit", "entries")).forEach { (field, store, key) ->
        val incoming = backup.optJSONArray(field) ?: return@forEach
        val prefs = context.getSharedPreferences(store, 0)
        val combined = if (merge) rampMergeRecords(JSONArray(prefs.getString(key, "[]") ?: "[]"), incoming, "id") else incoming
        val result = if (field == "editHistory") JSONArray().apply {
            (0 until combined.length()).map { combined.getJSONObject(it) }.sortedByDescending { it.optLong("at") }.take(100).forEach { put(it) }
        } else combined
        check(prefs.edit().putString(key, result.toString()).commit())
    }
}

class RampBackupWorker(context: Context, params: androidx.work.WorkerParameters) : androidx.work.Worker(context, params) {
    override fun doWork(): Result {
        val context = applicationContext
        val prefs = context.getSharedPreferences("ramp_local_recovery", 0)
        if (!prefs.getBoolean("automatic", false)) return Result.success()
        return try {
            val bytes = rampRecoverySnapshot(context).toByteArray(Charsets.UTF_8)
            val file = android.util.AtomicFile(File(context.noBackupFilesDir, "ramp-recovery.json"))
            val stream = file.startWrite()
            try { stream.write(bytes); file.finishWrite(stream) } catch (e: Exception) { file.failWrite(stream); throw e }
            prefs.edit().putString("last", uaeFormat(System.currentTimeMillis(), "dd/MM/yyyy HH:mm")).commit()
            Result.success()
        } catch (e: Exception) { Result.retry() }
    }
}

