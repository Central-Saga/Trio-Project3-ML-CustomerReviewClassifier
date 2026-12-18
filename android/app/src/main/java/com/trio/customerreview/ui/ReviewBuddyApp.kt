package com.trio.customerreview.ui

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.trio.customerreview.R
import com.trio.customerreview.domain.HistoryItem
import com.trio.customerreview.domain.SentimentLabel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Root composable aplikasi dengan navigasi bottom bar 4 tab.
 *
 * Logika bisnis di ViewModel Hilt; penyimpanan lewat repository.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReviewBuddyApp(
    tokenizerReady: Boolean,
    onPredictionFailure: (String) -> Unit,
) {
    val reviewVm = hiltViewModel<ReviewViewModel>()
    val historyVm = hiltViewModel<HistoryViewModel>()
    var selectedTab by remember { mutableStateOf(0) }

    val historyItems by historyVm.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val uiState by reviewVm.uiState.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.app_title)) })
        },
        bottomBar = {
            NavigationBar {
                val tabs =
                    listOf(
                        stringResource(R.string.nav_home) to R.drawable.ic_home_outline,
                        stringResource(R.string.nav_analysis) to R.drawable.ic_analysis_outline,
                        stringResource(R.string.nav_history) to R.drawable.ic_history_outline,
                        stringResource(R.string.nav_settings) to R.drawable.ic_settings_outline,
                    )
                tabs.forEachIndexed { index, entry ->
                    val title = entry.first
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = {
                            Icon(
                                painter = painterResource(entry.second),
                                contentDescription = title,
                            )
                        },
                        label = { Text(title) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier =
            Modifier
                .padding(innerPadding)
                .fillMaxSize(),
        ) {
            when (selectedTab) {
                TAB_HOME -> {
                    HomeScreen()
                }

                TAB_ANALYSIS -> {
                    AnalysisScreen(
                        tokenizerReady = tokenizerReady,
                        uiState = uiState,
                        onPredict = { text -> reviewVm.predict(text) },
                        onPredictionFailure = onPredictionFailure,
                    )
                }

                TAB_HISTORY -> {
                    HistoryScreen(
                        historyItems = historyItems,
                        onClear = { historyVm.clearHistory() },
                    )
                }

                TAB_SETTINGS -> {
                    SettingsScreen()
                }
            }
        }
    }
}

/**
 * Layar beranda.
 */
@Composable
fun HomeScreen() {
    Column(
        modifier =
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.home_greeting),
            fontSize = 24.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.size(16.dp))
        Text(
            text = stringResource(R.string.home_title),
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.size(24.dp))
        Text(
            text = stringResource(R.string.how_it_works_message),
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Layar analisis: input teks, tombol prediksi, hasil.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalysisScreen(
    tokenizerReady: Boolean,
    uiState: PredictionUiState,
    onPredict: (String) -> Unit,
    onPredictionFailure: (String) -> Unit,
) {
    var inputText by remember { mutableStateOf("") }
    val analyzeLabel = stringResource(R.string.analyze_button)

    Column(
        modifier =
        Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        OutlinedTextField(
            value = inputText,
            onValueChange = { inputText = it },
            label = { Text(stringResource(R.string.analysis_input_title)) },
            placeholder = { Text(stringResource(R.string.input_hint)) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
            maxLines = 5,
        )

        Button(
            onClick = { onPredict(inputText) },
            enabled =
            tokenizerReady &&
                inputText.isNotBlank() &&
                uiState !is PredictionUiState.Loading,
            modifier =
            Modifier
                .fillMaxWidth()
                .semantics { contentDescription = analyzeLabel },
        ) {
            if (uiState is PredictionUiState.Loading) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Spacer(Modifier.size(8.dp))
                    Text(stringResource(R.string.processing_button))
                }
            } else {
                Text(analyzeLabel)
            }
        }

        when (val state = uiState) {
            is PredictionUiState.Success -> {
                ResultCard(
                    label = state.label,
                    confidence = state.confidence,
                )
            }

            is PredictionUiState.Failed -> {
                LaunchedEffect(state) {
                    onPredictionFailure(state.reason)
                }
                Text(
                    text = state.reason,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                )
            }

            else -> {
                Spacer(Modifier.size(0.dp))
            }
        }
    }
}

/**
 * Kartu hasil analisis.
 */
@Composable
fun ResultCard(
    label: SentimentLabel,
    confidence: Float,
) {
    val sentimentText: String
    val color: androidx.compose.ui.graphics.Color
    when (label) {
        SentimentLabel.POSITIVE -> {
            sentimentText = stringResource(R.string.sentiment_positive)
            color = MaterialTheme.colorScheme.tertiary
        }

        SentimentLabel.NEGATIVE -> {
            sentimentText = stringResource(R.string.sentiment_negative)
            color = MaterialTheme.colorScheme.error
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.1f)),
    ) {
        Column(
            modifier =
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = stringResource(R.string.result_title),
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text = sentimentText,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold,
                color = color,
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text =
                stringResource(
                    R.string.confidence_format,
                    String.format(Locale.ROOT, "%.2f", confidence * PERCENT_FACTOR),
                ),
            )
        }
    }
}

/**
 * Layar riwayat analisis.
 */
@Composable
fun HistoryScreen(
    historyItems: List<HistoryItem>,
    onClear: () -> Unit,
) {
    if (historyItems.isEmpty()) {
        Column(
            modifier =
            Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(R.string.history_empty),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.size(8.dp))
            Text(
                text = stringResource(R.string.history_footer),
                fontSize = 12.sp,
            )
        }
    } else {
        Column(
            modifier =
            Modifier
                .fillMaxSize()
                .padding(16.dp),
        ) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(historyItems) { item ->
                    HistoryCard(item = item)
                }
            }
            Spacer(Modifier.size(16.dp))
            Button(
                onClick = onClear,
                modifier = Modifier.fillMaxWidth(),
                colors =
                ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
            ) {
                Text(stringResource(R.string.history_clear_all))
            }
        }
    }
}

/**
 * Kartu riwayat per item.
 */
@Composable
fun HistoryCard(item: HistoryItem) {
    val sentimentLabel = SentimentLabel.fromStorageValue(item.label) ?: SentimentLabel.NEGATIVE
    val sentimentText: String
    val color: androidx.compose.ui.graphics.Color
    when (sentimentLabel) {
        SentimentLabel.POSITIVE -> {
            sentimentText = stringResource(R.string.sentiment_positive)
            color = MaterialTheme.colorScheme.tertiary
        }

        SentimentLabel.NEGATIVE -> {
            sentimentText = stringResource(R.string.sentiment_negative)
            color = MaterialTheme.colorScheme.error
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.1f)),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = item.review,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.size(8.dp))
                Text(text = sentimentText, fontWeight = FontWeight.Bold, color = color)
            }
            Spacer(Modifier.size(8.dp))
            Text(
                text =
                SimpleDateFormat(
                    stringResource(R.string.history_date_pattern),
                    Locale.getDefault(),
                ).format(Date(item.timestamp)),
                fontSize = 12.sp,
            )
            Spacer(Modifier.size(4.dp))
            Text(
                text =
                stringResource(
                    R.string.history_confidence_format,
                    String.format(Locale.ROOT, "%.2f", item.confidence * PERCENT_FACTOR),
                ),
                fontSize = 12.sp,
            )
        }
    }
}

/**
 * Layar pengaturan: bahasa antarmuka + info aplikasi.
 */
@Composable
fun SettingsScreen() {
    var language by remember { mutableStateOf("id") }

    Column(
        modifier =
        Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.language_title),
            fontWeight = FontWeight.Bold,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = language == "id",
                onClick = {
                    language = "id"
                    setAppLocale("id-ID")
                },
            )
            Text(stringResource(R.string.language_indonesian))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RadioButton(
                selected = language == "en",
                onClick = {
                    language = "en"
                    setAppLocale("en-US")
                },
            )
            Text(stringResource(R.string.language_english))
        }

        Spacer(Modifier.size(24.dp))
        Text(
            text = stringResource(R.string.about_title),
            fontWeight = FontWeight.Bold,
        )
        Text(stringResource(R.string.about_description))
        Spacer(Modifier.size(8.dp))
        Text(stringResource(R.string.footer_model), fontSize = 12.sp)
        Text(
            text = stringResource(R.string.footer_offline),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// Konstanta untuk indeks tab (menggabungkan magic numbers).
private const val TAB_HOME = 0
private const val TAB_ANALYSIS = 1
private const val TAB_HISTORY = 2
private const val TAB_SETTINGS = 3

// Faktor persentase confidence (0-1 -> 0-100).
private const val PERCENT_FACTOR = 100f

/**
 * Ganti locale aplikasi via AppCompatDelegate.
 */
private fun setAppLocale(localeTag: String) {
    AppCompatDelegate.setApplicationLocales(
        LocaleListCompat.forLanguageTags(localeTag),
    )
}
