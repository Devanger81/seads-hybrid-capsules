package org.seads.capsules.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AirplanemodeActive
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import org.seads.capsules.ai.FirebaseRuntimeConfig
import org.seads.capsules.core.HybridTelemetry
import org.seads.capsules.core.InferenceRoute
import org.seads.capsules.core.SeadRecord
import org.seads.capsules.core.VerifiedCitation
import org.seads.capsules.core.WitnessAuditResult
import org.seads.capsules.core.WitnessStatus
import org.seads.capsules.core.WitnessVerdict
import org.seads.capsules.ui.theme.CloudViolet
import org.seads.capsules.ui.theme.NpuCyan
import org.seads.capsules.ui.theme.ObsidianBg
import org.seads.capsules.ui.theme.QuarantineCrimson
import org.seads.capsules.ui.theme.QuarantineCrimsonDim
import org.seads.capsules.ui.theme.SlateBorder
import org.seads.capsules.ui.theme.SlateElevated
import org.seads.capsules.ui.theme.SlateSurface
import org.seads.capsules.ui.theme.SovereignGold
import org.seads.capsules.ui.theme.TextPrimary
import org.seads.capsules.ui.theme.TextSecondary
import org.seads.capsules.ui.theme.WitnessEmerald
import org.seads.capsules.ui.theme.WitnessEmeraldDim

@Composable
fun SeadsFoldApp(vm: SeadsViewModel = viewModel()) {
  val state by vm.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val focusManager = LocalFocusManager.current

  var showAddEntryDialog by rememberSaveable { mutableStateOf(false) }
  var showEncryptDialog by rememberSaveable { mutableStateOf(false) }
  var showFirebaseDialog by rememberSaveable { mutableStateOf(false) }
  var showQuickGuide by rememberSaveable { mutableStateOf(true) }
  var pendingExportContent by remember { mutableStateOf<String?>(null) }
  var compactTab by rememberSaveable { mutableIntStateOf(1) }

  LaunchedEffect(state.digitizedDraft) {
    if (state.digitizedDraft != null) {
      showAddEntryDialog = true
    }
  }

  val importLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri ->
    if (uri != null) {
      runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
          vm.importRawJson(it.readText())
        }
      }
    }
  }

  val exportLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json"),
  ) { uri ->
    val payload = pendingExportContent
    if (uri != null && payload != null) {
      runCatching {
        context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
          it.write(payload)
        }
      }
    }
    pendingExportContent = null
  }

  val cameraLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.TakePicturePreview(),
  ) { bitmap ->
    if (bitmap != null) {
      vm.digitizeBitmap(bitmap)
    }
  }

  val galleryLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.GetContent(),
  ) { uri ->
    if (uri != null) {
      runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
          val bmp = BitmapFactory.decodeStream(stream)
          if (bmp != null) vm.digitizeBitmap(bmp)
        }
      }
    }
  }

  BoxWithConstraints(
    modifier = Modifier
      .fillMaxSize()
      .background(ObsidianBg)
      .statusBarsPadding()
      .navigationBarsPadding()
      .imePadding(),
  ) {
    val isFoldExpanded = maxWidth >= 680.dp

    Scaffold(
      containerColor = ObsidianBg,
      topBar = {
        SeadsTopHeader(
          state = state,
          isExpanded = isFoldExpanded,
          onToggleBlackout = vm::toggleBlackoutMode,
          onWarmUpNano = vm::downloadOrWarmUpNano,
          onOpenFirebaseConfig = { showFirebaseDialog = true },
        )
      },
      bottomBar = {
        if (!isFoldExpanded) {
          NavigationBar(containerColor = SlateSurface) {
            NavigationBarItem(
              selected = compactTab == 0,
              onClick = { compactTab = 0 },
              icon = { Icon(Icons.Default.Inventory2, contentDescription = "Binders") },
              label = { Text("1. Binders") },
            )
            NavigationBarItem(
              selected = compactTab == 1,
              onClick = { compactTab = 1 },
              icon = { Icon(Icons.Default.VerifiedUser, contentDescription = "Ask AI") },
              label = { Text("2. Ask AI") },
            )
            NavigationBarItem(
              selected = compactTab == 2,
              onClick = { compactTab = 2 },
              icon = { Icon(Icons.Default.Shield, contentDescription = "Saved Pages") },
              label = { Text("3. Pages") },
            )
          }
        }
      },
    ) { innerPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
      ) {
        if (showQuickGuide) {
          QuickHowToBanner(onDismiss = { showQuickGuide = false })
        }

        state.bannerMessage?.let { msg ->
          Surface(
            color = SlateElevated,
            border = BorderStroke(1.dp, NpuCyan.copy(alpha = 0.45f)),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 14.dp, vertical = 4.dp)
              .clickable { vm.dismissBanner() },
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                Icons.Default.Memory,
                contentDescription = null,
                tint = NpuCyan,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = msg,
                color = TextPrimary,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
              )
              Text("OK", color = NpuCyan, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
          }
        }

        if (isFoldExpanded) {
          Row(
            modifier = Modifier
              .fillMaxSize()
              .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            VaultAndRecordsPane(
              state = state,
              onSelectCapsule = vm::selectCapsule,
              onImportClick = { importLauncher.launch(arrayOf("*/*")) },
              onExportPlainClick = {
                vm.exportActivePlainJson()?.let { (name, json) ->
                  pendingExportContent = json
                  exportLauncher.launch(name)
                }
              },
              onExportEncryptedClick = { showEncryptDialog = true },
              onAddEntryClick = { showAddEntryDialog = true },
              onCameraScanClick = { cameraLauncher.launch(null) },
              onGalleryScanClick = { galleryLauncher.launch("image/*") },
              onToggleTamper = vm::toggleTamperSimulation,
              modifier = Modifier
                .weight(0.44f)
                .fillMaxHeight(),
            )

            WitnessQueryStudioPane(
              state = state,
              presets = vm.presetPromptsFor(state.activeCapsule?.id),
              onQueryChange = vm::setQueryInput,
              onSubmitQuery = {
                focusManager.clearFocus()
                vm.runQuery()
              },
              onSelectPreset = {
                focusManager.clearFocus()
                vm.runQuery(it)
              },
              onRunHallucinationTest = {
                focusManager.clearFocus()
                vm.runHallucinationQuarantineDemo()
              },
              modifier = Modifier
                .weight(0.56f)
                .fillMaxHeight(),
            )
          }
        } else {
          Box(
            modifier = Modifier
              .fillMaxSize()
              .padding(horizontal = 12.dp, vertical = 6.dp),
          ) {
            when (compactTab) {
              0 -> VaultAndRecordsPane(
                state = state,
                showRecordsSection = false,
                onSelectCapsule = {
                  vm.selectCapsule(it)
                  compactTab = 1
                },
                onImportClick = { importLauncher.launch(arrayOf("*/*")) },
                onExportPlainClick = {
                  vm.exportActivePlainJson()?.let { (name, json) ->
                    pendingExportContent = json
                    exportLauncher.launch(name)
                  }
                },
                onExportEncryptedClick = { showEncryptDialog = true },
                onAddEntryClick = { showAddEntryDialog = true },
                onCameraScanClick = { cameraLauncher.launch(null) },
                onGalleryScanClick = { galleryLauncher.launch("image/*") },
                onToggleTamper = vm::toggleTamperSimulation,
                modifier = Modifier.fillMaxSize(),
              )
              1 -> WitnessQueryStudioPane(
                state = state,
                presets = vm.presetPromptsFor(state.activeCapsule?.id),
                onQueryChange = vm::setQueryInput,
                onSubmitQuery = {
                  focusManager.clearFocus()
                  vm.runQuery()
                },
                onSelectPreset = {
                  focusManager.clearFocus()
                  vm.runQuery(it)
                },
                onRunHallucinationTest = {
                  focusManager.clearFocus()
                  vm.runHallucinationQuarantineDemo()
                },
                modifier = Modifier.fillMaxSize(),
              )
              else -> VaultAndRecordsPane(
                state = state,
                showCapsulePicker = false,
                onSelectCapsule = vm::selectCapsule,
                onImportClick = { importLauncher.launch(arrayOf("*/*")) },
                onExportPlainClick = {
                  vm.exportActivePlainJson()?.let { (name, json) ->
                    pendingExportContent = json
                    exportLauncher.launch(name)
                  }
                },
                onExportEncryptedClick = { showEncryptDialog = true },
                onAddEntryClick = { showAddEntryDialog = true },
                onCameraScanClick = { cameraLauncher.launch(null) },
                onGalleryScanClick = { galleryLauncher.launch("image/*") },
                onToggleTamper = vm::toggleTamperSimulation,
                modifier = Modifier.fillMaxSize(),
              )
            }
          }
        }
      }
    }
  }

  if (showAddEntryDialog) {
    AddRecordDialog(
      draft = state.digitizedDraft,
      defaultSteward = state.activeCapsule?.steward.orEmpty(),
      onDismiss = {
        showAddEntryDialog = false
        vm.clearDigitizedDraft()
      },
      onConfirm = { title, author, tags, content ->
        vm.appendRecord(title, author, tags, content)
        showAddEntryDialog = false
      },
    )
  }

  if (showEncryptDialog) {
    PassphraseDialog(
      title = "Password-Lock & Export Binder",
      subtitle = "Seals this binder with AES-256 encryption so you can back it up or open it on your laptop.",
      confirmLabel = "Lock & Save File",
      onDismiss = { showEncryptDialog = false },
      onConfirm = { pass ->
        showEncryptDialog = false
        vm.exportActiveEncryptedJson(pass)?.let { (name, json) ->
          pendingExportContent = json
          exportLauncher.launch(name)
        }
      },
    )
  }

  state.pendingEncryptedEnvelope?.let { env ->
    PassphraseDialog(
      title = "Unlock ${env.titleHint.ifBlank { "Locked Binder" }}",
      subtitle = "Enter the password used when this .sead.enc file was locked.",
      confirmLabel = "Unlock & Verify",
      onDismiss = vm::cancelUnlockEnvelope,
      onConfirm = vm::unlockPendingEnvelope,
    )
  }

  if (showFirebaseDialog) {
    FirebaseConnectionDialog(
      initial = state.firebaseConfig,
      hardwareState = state.hardwareState,
      onDismiss = { showFirebaseDialog = false },
      onSave = { cfg ->
        vm.saveFirebaseConnection(cfg)
        showFirebaseDialog = false
      },
    )
  }
}

@Composable
private fun QuickHowToBanner(onDismiss: () -> Unit) {
  Surface(
    color = WitnessEmeraldDim.copy(alpha = 0.35f),
    border = BorderStroke(1.dp, WitnessEmerald.copy(alpha = 0.55f)),
    shape = RoundedCornerShape(10.dp),
    modifier = Modifier
      .fillMaxWidth()
      .padding(horizontal = 14.dp, vertical = 4.dp),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "HOW IT WORKS:  ① Pick a binder on the left (or snap/add a page)   →   ② Tap a sample question on the right   →   ③ Phone AI answers offline & proves the exact quote!",
          fontSize = 11.sp,
          fontWeight = FontWeight.SemiBold,
          color = TextPrimary,
          lineHeight = 16.sp,
        )
      }
      IconButton(onClick = onDismiss, modifier = Modifier.size(26.dp)) {
        Icon(
          Icons.Default.Close,
          contentDescription = "Hide guide",
          tint = TextSecondary,
          modifier = Modifier.size(16.dp),
        )
      }
    }
  }
}

@Composable
private fun SeadsTopHeader(
  state: SeadsUiState,
  isExpanded: Boolean,
  onToggleBlackout: (Boolean) -> Unit,
  onWarmUpNano: () -> Unit,
  onOpenFirebaseConfig: () -> Unit,
) {
  Surface(
    color = SlateSurface,
    border = BorderStroke(1.dp, SlateBorder),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 14.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
        Box(
          modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(9.dp))
            .background(WitnessEmeraldDim),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            Icons.Default.Shield,
            contentDescription = null,
            tint = WitnessEmerald,
            modifier = Modifier.size(20.dp),
          )
        }
        Spacer(Modifier.width(10.dp))
        Column {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
              text = "SEADs",
              fontWeight = FontWeight.ExtraBold,
              fontSize = 18.sp,
              color = TextPrimary,
            )
            Spacer(Modifier.width(6.dp))
            Text(
              text = if (isExpanded) "OFFLINE VERIFIED KNOWLEDGE BINDERS" else "OFFLINE BINDERS",
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              color = SovereignGold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          Text(
            text = state.hardwareState.statusLabel,
            fontSize = 11.sp,
            color = if (state.hardwareState.isAvailable) NpuCyan else TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }

      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        if (state.hardwareState.isDownloadable) {
          AssistChip(
            onClick = onWarmUpNano,
            label = { Text("Pull Nano", fontSize = 11.sp) },
            leadingIcon = {
              Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(15.dp))
            },
          )
        }

        Surface(
          color = if (state.blackoutMode) QuarantineCrimsonDim else SlateElevated,
          border = BorderStroke(
            1.dp,
            if (state.blackoutMode) QuarantineCrimson else SlateBorder,
          ),
          shape = RoundedCornerShape(20.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
          ) {
            Icon(
              Icons.Default.AirplanemodeActive,
              contentDescription = null,
              tint = if (state.blackoutMode) QuarantineCrimson else TextSecondary,
              modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
              text = if (isExpanded) "Offline Only" else "Offline",
              fontSize = 11.sp,
              color = TextPrimary,
            )
            Spacer(Modifier.width(4.dp))
            Switch(
              checked = state.blackoutMode,
              onCheckedChange = onToggleBlackout,
              colors = SwitchDefaults.colors(checkedThumbColor = QuarantineCrimson),
            )
          }
        }

        IconButton(onClick = onOpenFirebaseConfig) {
          Icon(
            imageVector = if (state.hardwareState.cloudConfigured) Icons.Default.CloudDone else Icons.Default.Settings,
            contentDescription = "Cloud Fallback Settings",
            tint = if (state.hardwareState.cloudConfigured) WitnessEmerald else TextSecondary,
          )
        }
      }
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VaultAndRecordsPane(
  state: SeadsUiState,
  showCapsulePicker: Boolean = true,
  showRecordsSection: Boolean = true,
  onSelectCapsule: (String) -> Unit,
  onImportClick: () -> Unit,
  onExportPlainClick: () -> Unit,
  onExportEncryptedClick: () -> Unit,
  onAddEntryClick: () -> Unit,
  onCameraScanClick: () -> Unit,
  onGalleryScanClick: () -> Unit,
  onToggleTamper: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val active = state.activeCapsule
  val integrity = state.integrityReport

  LazyColumn(
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(8.dp),
    contentPadding = PaddingValues(bottom = 20.dp),
  ) {
    if (showCapsulePicker) {
      item {
        Card(
          colors = CardDefaults.cardColors(containerColor = SlateSurface),
          border = BorderStroke(1.dp, SlateBorder),
        ) {
          Column(modifier = Modifier.padding(12.dp)) {
            Text(
              "1. CHOOSE A BINDER (OR ADD YOUR OWN PAGE)",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = SovereignGold,
            )
            Spacer(Modifier.height(6.dp))

            state.capsules.forEach { cap ->
              val selected = cap.id == active?.id
              Surface(
                color = if (selected) SlateElevated else ObsidianBg,
                border = BorderStroke(
                  if (selected) 1.5.dp else 1.dp,
                  if (selected) WitnessEmerald else SlateBorder,
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(vertical = 3.dp)
                  .clickable { onSelectCapsule(cap.id) },
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      cap.title,
                      fontWeight = FontWeight.SemiBold,
                      fontSize = 13.sp,
                      color = TextPrimary,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                      cap.category,
                      fontSize = 10.sp,
                      color = if (selected) WitnessEmerald else TextSecondary,
                    )
                  }
                  Spacer(Modifier.width(6.dp))
                  Text(
                    "${cap.recordCount} pages",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = WitnessEmerald,
                  )
                }
              }
            }

            Spacer(Modifier.height(8.dp))
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Button(
                onClick = onCameraScanClick,
                colors = ButtonDefaults.buttonColors(containerColor = SlateElevated),
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Default.CameraAlt, null, tint = NpuCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Scan Page", fontSize = 11.sp, color = TextPrimary, maxLines = 1)
              }
              Button(
                onClick = onAddEntryClick,
                colors = ButtonDefaults.buttonColors(containerColor = SlateElevated),
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Default.Add, null, tint = WitnessEmerald, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(5.dp))
                Text("Write Note", fontSize = 11.sp, color = TextPrimary, maxLines = 1)
              }
            }

            Spacer(Modifier.height(6.dp))
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
              AssistChip(
                onClick = onGalleryScanClick,
                label = { Text("From Photos", fontSize = 10.sp) },
                leadingIcon = { Icon(Icons.Default.PhotoLibrary, null, Modifier.size(14.dp)) },
              )
              AssistChip(
                onClick = onExportPlainClick,
                label = { Text("Save File", fontSize = 10.sp) },
                leadingIcon = { Icon(Icons.Default.FileUpload, null, Modifier.size(14.dp)) },
              )
              AssistChip(
                onClick = onImportClick,
                label = { Text("Open File", fontSize = 10.sp) },
                leadingIcon = { Icon(Icons.Default.FileOpen, null, Modifier.size(14.dp)) },
              )
              AssistChip(
                onClick = onExportEncryptedClick,
                label = { Text("Password Lock", fontSize = 10.sp) },
                leadingIcon = { Icon(Icons.Default.Lock, null, Modifier.size(14.dp)) },
              )
            }
          }
        }
      }
    }

    if (showRecordsSection && active != null) {
      item {
        val ok = integrity?.valid != false
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
              imageVector = if (ok) Icons.Default.CheckCircle else Icons.Default.Warning,
              contentDescription = null,
              tint = if (ok) WitnessEmerald else QuarantineCrimson,
              modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
              text = if (ok) "SAVED PAGES (TAMPER-LOCKED)" else "WARNING: PAGE TAMPERED!",
              fontSize = 11.sp,
              fontWeight = FontWeight.Bold,
              color = if (ok) WitnessEmerald else QuarantineCrimson,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          TextButton(onClick = onToggleTamper) {
            Icon(Icons.Default.BugReport, null, Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(
              if (state.isTamperSimulated) "Restore Clean" else "Demo Tamper",
              fontSize = 11.sp,
            )
          }
        }
      }

      items(active.records, key = { it.id }) { rec ->
        val tampered = integrity?.tamperedRecordIds?.contains(rec.id) == true
        RecordLeafCard(record = rec, isTampered = tampered)
      }
    }
  }
}

@Composable
private fun RecordLeafCard(record: SeadRecord, isTampered: Boolean) {
  var expanded by rememberSaveable(record.id) { mutableStateOf(false) }
  Card(
    colors = CardDefaults.cardColors(containerColor = SlateSurface),
    border = BorderStroke(1.dp, if (isTampered) QuarantineCrimson else SlateBorder),
    modifier = Modifier
      .fillMaxWidth()
      .clickable { expanded = !expanded },
  ) {
    Column(modifier = Modifier.padding(11.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = record.title,
          fontSize = 13.sp,
          fontWeight = FontWeight.SemiBold,
          color = if (isTampered) QuarantineCrimson else TextPrimary,
          modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(6.dp))
        Text(
          text = if (expanded) "Hide" else "Read",
          fontSize = 11.sp,
          color = NpuCyan,
        )
      }
      Text(
        text = "${record.author} · ${record.recordedAt}",
        fontSize = 11.sp,
        color = TextSecondary,
      )
      Spacer(Modifier.height(4.dp))
      Text(
        text = record.content,
        fontSize = 12.sp,
        color = TextPrimary.copy(alpha = 0.92f),
        maxLines = if (expanded) 50 else 2,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
private fun WitnessQueryStudioPane(
  state: SeadsUiState,
  presets: List<String>,
  onQueryChange: (String) -> Unit,
  onSubmitQuery: () -> Unit,
  onSelectPreset: (String) -> Unit,
  onRunHallucinationTest: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val listState = rememberLazyListState()

  // Automatically scroll smoothly so the answer + verified quote cards appear right in view!
  LaunchedEffect(state.lastAudit) {
    if (state.lastAudit != null) {
      runCatching { listState.animateScrollToItem(1) }
    }
  }

  LazyColumn(
    state = listState,
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(10.dp),
    contentPadding = PaddingValues(bottom = 24.dp),
  ) {
    item {
      Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, SlateBorder),
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                "2. ASK YOUR BINDER (ZERO GUESSWORK)",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = NpuCyan,
              )
              Text(
                "Active: ${state.activeCapsule?.title.orEmpty()}",
                fontSize = 12.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            if (state.isQuerying || state.isDigitizing) {
              CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = NpuCyan,
              )
            }
          }

          Spacer(Modifier.height(8.dp))
          Text(
            "Tap a ready-made question to test:",
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = SovereignGold,
          )
          Spacer(Modifier.height(4.dp))
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            presets.forEach { preset ->
              AssistChip(
                onClick = { onSelectPreset(preset) },
                label = {
                  Text(
                    preset,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                },
                colors = AssistChipDefaults.assistChipColors(containerColor = SlateElevated),
              )
            }
          }

          Spacer(Modifier.height(8.dp))
          OutlinedTextField(
            value = state.queryInput,
            onValueChange = onQueryChange,
            label = {
              Text("Or type a question about this binder", maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 3,
          )

          Spacer(Modifier.height(10.dp))
          Button(
            onClick = onSubmitQuery,
            enabled = !state.isQuerying && state.queryInput.isNotBlank(),
            colors = ButtonDefaults.buttonColors(containerColor = WitnessEmerald),
            modifier = Modifier
              .fillMaxWidth()
              .height(48.dp),
          ) {
            Icon(
              Icons.AutoMirrored.Filled.Send,
              contentDescription = null,
              modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
              text = when {
                state.isQuerying -> "Reading Binder on Phone NPU..."
                state.blackoutMode -> "Ask Offline (Phone Chip Only)"
                else -> "Ask Binder & Prove Exact Quote"
              },
              fontWeight = FontWeight.Bold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          Spacer(Modifier.height(6.dp))
          OutlinedButton(
            onClick = onRunHallucinationTest,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(
              "Demo: Watch SEADs Catch & Block a Fake AI Number",
              fontSize = 11.sp,
              color = SovereignGold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }

    state.lastAudit?.let { audit ->
      item {
        WitnessVerdictCard(audit)
      }
    }

    state.lastTelemetry?.let { tel ->
      item {
        TelemetryBadgeCard(tel)
      }
    }

    state.lastAudit?.let { audit ->
      if (audit.citations.isNotEmpty()) {
        item {
          Text(
            "EXACT PROOF QUOTES FROM YOUR SAVED PAGES:",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = WitnessEmerald,
            modifier = Modifier.padding(horizontal = 4.dp),
          )
        }
        items(audit.citations) { cit ->
          VerifiedCitationCard(cit)
        }
      }
    }
  }
}

@Composable
private fun TelemetryBadgeCard(tel: HybridTelemetry) {
  val accent = when (tel.inferenceSource) {
    InferenceRoute.ON_DEVICE -> NpuCyan
    InferenceRoute.IN_CLOUD -> CloudViolet
    InferenceRoute.NON_GENERATIVE_BM25 -> SovereignGold
  }
  val routeTag = when (tel.inferenceSource) {
    InferenceRoute.ON_DEVICE -> "ANSWERED ON PHONE CHIP (GEMINI NANO · ZERO INTERNET)"
    InferenceRoute.IN_CLOUD -> "ANSWERED VIA CLOUD FALLBACK (FIREBASE AI LOGIC)"
    InferenceRoute.NON_GENERATIVE_BM25 -> "EXACT SENTENCE LOOKUP (DETERMINISTIC OFFLINE)"
  }

  val friendlySeconds = String.format("%.1f sec", tel.latencyMs / 1000.0)
  val subtitleLine = when (tel.inferenceSource) {
    InferenceRoute.ON_DEVICE -> "Private on Galaxy Z Fold 8 chip · $friendlySeconds · Checked ${tel.contextRecordCount} saved pages"
    InferenceRoute.IN_CLOUD -> "Cloud Gemini fallback · $friendlySeconds · Checked ${tel.contextRecordCount} saved pages"
    InferenceRoute.NON_GENERATIVE_BM25 -> "Direct offline page lookup · $friendlySeconds · Checked ${tel.contextRecordCount} saved pages"
  }

  Card(
    colors = CardDefaults.cardColors(containerColor = SlateElevated),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
  ) {
    Column(modifier = Modifier.padding(12.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
          modifier = Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(accent),
        )
        Spacer(Modifier.width(6.dp))
        Text(
          routeTag,
          fontSize = 11.sp,
          fontWeight = FontWeight.Bold,
          color = accent,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(Modifier.height(3.dp))
      Text(
        subtitleLine,
        fontSize = 11.sp,
        color = TextSecondary,
      )
    }
  }
}

@Composable
private fun WitnessVerdictCard(audit: WitnessAuditResult) {
  val (bg, border, title) = when (audit.overallVerdict) {
    WitnessVerdict.WITNESS_SEALED -> Triple(
      WitnessEmeraldDim.copy(alpha = 0.55f),
      WitnessEmerald,
      "✓ VERIFIED WORD-FOR-WORD (${audit.stats.passedCount}/${audit.stats.totalCitations} QUOTES MATCH SAVED PAGE)",
    )
    WitnessVerdict.HALLUCINATION_QUARANTINED -> Triple(
      QuarantineCrimsonDim,
      QuarantineCrimson,
      "⚠ BLOCKED FAKE AI QUOTE! (${audit.stats.rejectedCount} CLAIM NOT FOUND IN SAVED PAGE)",
    )
    WitnessVerdict.CAPSULE_TAMPERED -> Triple(
      QuarantineCrimsonDim,
      QuarantineCrimson,
      "⚠ DANGER: SAVED PAGE WAS ALTERED / TAMPERED!",
    )
    WitnessVerdict.UNANCHORED_RESPONSE -> Triple(
      SlateElevated,
      SovereignGold,
      "NOTE: ANSWER HAS NO DIRECT QUOTE FROM THIS BINDER",
    )
  }

  Card(
    colors = CardDefaults.cardColors(containerColor = bg),
    border = BorderStroke(1.5.dp, border),
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Text(title, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = border)
      Spacer(Modifier.height(8.dp))
      Text(audit.answer, fontSize = 15.sp, color = TextPrimary, lineHeight = 22.sp)
    }
  }
}

@Composable
private fun VerifiedCitationCard(cit: VerifiedCitation) {
  val passed = cit.status != WitnessStatus.WITNESS_REJECTED
  val accent = if (passed) WitnessEmerald else QuarantineCrimson

  Card(
    colors = CardDefaults.cardColors(containerColor = SlateSurface),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.7f)),
  ) {
    Column(modifier = Modifier.padding(12.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          "Source Page: ${cit.recordTitle}",
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold,
          color = TextPrimary,
          modifier = Modifier.weight(1f),
        )
        Text(
          if (passed) "EXACT MATCH" else "FAKE / REJECTED",
          fontSize = 10.sp,
          fontWeight = FontWeight.Bold,
          fontFamily = FontFamily.Monospace,
          color = accent,
        )
      }
      Spacer(Modifier.height(6.dp))
      Surface(
        color = ObsidianBg,
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(
          text = "\"${cit.verbatimQuote}\"",
          fontSize = 12.sp,
          fontFamily = FontFamily.Serif,
          color = TextPrimary,
          modifier = Modifier.padding(10.dp),
        )
      }
      Spacer(Modifier.height(4.dp))
      Text(
        text = cit.reason,
        fontSize = 10.sp,
        color = accent,
      )
    }
  }
}

@Composable
private fun AddRecordDialog(
  draft: org.seads.capsules.core.DigitizedRecordDraft?,
  defaultSteward: String,
  onDismiss: () -> Unit,
  onConfirm: (String, String, String, String) -> Unit,
) {
  var title by remember(draft) { mutableStateOf(draft?.title.orEmpty()) }
  var author by remember(draft) { mutableStateOf(draft?.author ?: defaultSteward) }
  var tags by remember(draft) { mutableStateOf(draft?.tags?.joinToString(", ").orEmpty()) }
  var content by remember(draft) { mutableStateOf(draft?.exactTranscription.orEmpty()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = {
      Text(
        if (draft != null) "Review Scanned Page & Save" else "Add a New Page to This Binder",
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Page Title (e.g., Mom's Apple Pie or Generator Spec)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = author,
          onValueChange = { author = it },
          label = { Text("Written By") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = tags,
          onValueChange = { tags = it },
          label = { Text("Keywords (optional, comma-separated)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = content,
          onValueChange = { content = it },
          label = { Text("Exact Text to Lock & Protect") },
          minLines = 4,
          maxLines = 7,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(title, author, tags, content) },
        enabled = content.isNotBlank(),
      ) {
        Text("Lock & Save Page")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun PassphraseDialog(
  title: String,
  subtitle: String,
  confirmLabel: String,
  onDismiss: () -> Unit,
  onConfirm: (String) -> Unit,
) {
  var passphrase by remember { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(subtitle, fontSize = 12.sp, color = TextSecondary)
        OutlinedTextField(
          value = passphrase,
          onValueChange = { passphrase = it },
          label = { Text("Password (at least 4 characters)") },
          visualTransformation = PasswordVisualTransformation(),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(passphrase) },
        enabled = passphrase.length >= 4,
      ) {
        Icon(Icons.Default.Key, contentDescription = null, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(confirmLabel)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    },
  )
}

@Composable
private fun FirebaseConnectionDialog(
  initial: FirebaseRuntimeConfig,
  hardwareState: org.seads.capsules.ai.AiCoreHardwareState,
  onDismiss: () -> Unit,
  onSave: (FirebaseRuntimeConfig) -> Unit,
) {
  var projectId by remember { mutableStateOf(initial.projectId) }
  var appId by remember { mutableStateOf(initial.applicationId) }
  var apiKey by remember { mutableStateOf(initial.apiKey) }
  var cloudModel by remember { mutableStateOf(initial.cloudModel) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Cloud Backup AI Settings (Optional)") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          "Phone AI Status: ${hardwareState.onDeviceModelName} (${hardwareState.statusLabel})",
          fontSize = 12.sp,
          color = NpuCyan,
        )
        HorizontalDivider(color = SlateBorder)
        Text(
          "Your Z Fold 8 already answers offline on its own chip! Connect Firebase AI Logic below only when you also want cloud Gemini fallback.",
          fontSize = 11.sp,
          color = TextSecondary,
        )
        OutlinedTextField(
          value = projectId,
          onValueChange = { projectId = it },
          label = { Text("Firebase projectId") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = appId,
          onValueChange = { appId = it },
          label = { Text("Android App ID (1:...:android:...)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = apiKey,
          onValueChange = { apiKey = it },
          label = { Text("Firebase API Key (AIza...)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = cloudModel,
          onValueChange = { cloudModel = it },
          label = { Text("Cloud Model (default: gemini-4-hydrogen)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onSave(
            FirebaseRuntimeConfig(
              projectId = projectId,
              applicationId = appId,
              apiKey = apiKey,
              cloudModel = cloudModel,
            ),
          )
        },
      ) {
        Text("Save")
      }
    },
    dismissButton = {
      Row {
        if (initial.isComplete) {
          TextButton(onClick = { onSave(FirebaseRuntimeConfig()) }) {
            Text("Disconnect", color = QuarantineCrimson)
          }
        }
        TextButton(onClick = onDismiss) { Text("Close") }
      }
    },
  )
}
