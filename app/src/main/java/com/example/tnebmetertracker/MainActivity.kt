package com.example.tnebmetertracker

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    MeterTrackerScreen()
                }
            }
        }
    }
}

@Composable
fun MeterTrackerScreen() {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("tneb_meter_prefs", Context.MODE_PRIVATE)
    }

    var serviceNumberInput by remember {
        mutableStateOf(prefs.getString("service_number", "") ?: "")
    }
    var previousReadingInput by remember {
        mutableStateOf(prefs.getString("last_bill_reading", "") ?: "")
    }
    var currentReadingInput by remember { mutableStateOf("") }
    var daysLeftInput by remember {
        mutableStateOf(prefs.getString("days_left", "30") ?: "30")
    }
    var statusMessage by remember { mutableStateOf("Take a photo or upload a meter snapshot.") }
    var isProcessing by remember { mutableStateOf(false) }

    fun scanMeterBitmap(bitmap: Bitmap) {
        isProcessing = true
        statusMessage = "Reading meter..."
        val image = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

        recognizer.process(image)
            .addOnSuccessListener { visionText ->
                val detectedNumber = extractKwhNumber(visionText.text)
                if (detectedNumber != null) {
                    currentReadingInput = detectedNumber
                    statusMessage = "Detected reading: $detectedNumber kWh"
                } else {
                    statusMessage = "Could not clearly detect kWh. Please try a clearer photo or enter manually."
                }
                isProcessing = false
            }
            .addOnFailureListener {
                statusMessage = "OCR failed: ${it.localizedMessage}"
                isProcessing = false
            }
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap != null) {
            scanMeterBitmap(bitmap)
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri))
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
            }
            scanMeterBitmap(bitmap)
        }
    }

    val prevReading = previousReadingInput.toDoubleOrNull()
    val currReading = currentReadingInput.toDoubleOrNull()
    val daysLeft = daysLeftInput.toIntOrNull()?.coerceAtLeast(1) ?: 1

    val usedUnits = if (prevReading != null && currReading != null && currReading >= prevReading) {
        currReading - prevReading
    } else null

    val remainingUnits = usedUnits?.let { 200.0 - it }
    val safeDailyLimit = remainingUnits?.let { if (it > 0) it / daysLeft else 0.0 }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(20.dp)
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "TNEB 200-Unit Subsidy Tracker",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Track your bi-monthly reading to stay within the 200-unit free tier.",
            fontSize = 13.sp,
            color = Color.Gray
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Service Number & Portal Button
        OutlinedTextField(
            value = serviceNumberInput,
            onValueChange = {
                serviceNumberInput = it
                prefs.edit().putString("service_number", it).apply()
            },
            label = { Text("Service Connection / Consumer No.") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedButton(
            onClick = {
                val number = serviceNumberInput.trim()
                if (number.isNotEmpty()) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("TNEB Consumer No", number))
                    Toast.makeText(context, "Consumer No. copied! Opening TNEB portal...", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Opening TNEB portal...", Toast.LENGTH_SHORT).show()
                }
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.tnebnet.org/awp/login"))
                context.startActivity(intent)
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Copy No. & Open TNEB Portal")
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Action Buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = { cameraLauncher.launch(null) },
                modifier = Modifier.weight(1f)
            ) {
                Text("Snap Meter")
            }
            OutlinedButton(
                onClick = {
                    galleryLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Upload Photo")
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        if (isProcessing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Text(
            text = statusMessage,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.secondary
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Input Fields (Auto-saved)
        OutlinedTextField(
            value = previousReadingInput,
            onValueChange = {
                previousReadingInput = it
                prefs.edit().putString("last_bill_reading", it).apply()
            },
            label = { Text("Last Bill Meter Reading (kWh) — Auto-saved") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = currentReadingInput,
            onValueChange = { currentReadingInput = it },
            label = { Text("Current Meter Reading (kWh)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(12.dp))

        OutlinedTextField(
            value = daysLeftInput,
            onValueChange = {
                daysLeftInput = it
                prefs.edit().putString("days_left", it).apply()
            },
            label = { Text("Days Left in Billing Cycle (out of 60)") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(24.dp))

        // Results Card
        if (usedUnits != null && remainingUnits != null && safeDailyLimit != null) {
            val isExceeded = remainingUnits < 0
            val cardColor = if (isExceeded) Color(0xFFFFEBEE) else Color(0xFFE8F5E9)
            val textColor = if (isExceeded) Color(0xFFC62828) else Color(0xFF2E7D32)

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = cardColor)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = if (isExceeded) "Limit Exceeded!" else "Within Subsidy Limit",
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp,
                        color = textColor
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Units Used So Far: %.1f units".format(usedUnits))
                    if (isExceeded) {
                        Text(
                            text = "Exceeded 200 units by: %.1f units".format(-remainingUnits),
                            fontWeight = FontWeight.SemiBold,
                            color = textColor
                        )
                    } else {
                        Text("Remaining Free Units: %.1f units".format(remainingUnits))
                        Text(
                            text = "Safe Daily Limit: %.2f units / day".format(safeDailyLimit),
                            fontWeight = FontWeight.SemiBold,
                            color = textColor
                        )
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { (usedUnits / 200.0).toFloat().coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = textColor
                    )
                }
            }
        }
    }
}

fun extractKwhNumber(rawText: String): String? {
    val kwhRegex = Regex("""(\d{3,7}(?:\.\d{1,2})?)\s*kWh""", RegexOption.IGNORE_CASE)
    kwhRegex.find(rawText)?.let {
        return it.groupValues[1]
    }

    val numberRegex = Regex("""\b\d{4,7}(?:\.\d{1,2})?\b""")
    val matches = numberRegex.findAll(rawText).map { it.value }.toList()
    return matches.maxByOrNull { it.replace(".", "").length }
}
