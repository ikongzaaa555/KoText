package com.ko.texteditor

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(),
                typography = Typography()
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    TextEditorScreen(context = this@MainActivity)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorScreen(context: Context) {
    var textFieldValue by remember { mutableStateOf(TextFieldValue("")) }
    var searchQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var showSearchPanel by remember { mutableStateOf(false) }

    var currentFileUri by remember { mutableStateOf<Uri?>(null) }
    var currentFileName by remember { mutableStateOf("Ko Editor") }
    var folderStack by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var folderFiles by remember { mutableStateOf<List<DocumentFile>>(emptyList()) }
    var isLoadingFiles by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val undoStack = remember { mutableStateListOf<TextFieldValue>() }
    val redoStack = remember { mutableStateListOf<TextFieldValue>() }

    val configuration = LocalConfiguration.current
    val paddingValue = when {
        configuration.screenWidthDp >= 600 -> 24.dp
        configuration.screenWidthDp >= 400 -> 16.dp
        else -> 8.dp
    }

    fun updateTextWithHistory(newValue: TextFieldValue) {
        if (newValue.text != textFieldValue.text) {
            undoStack.add(textFieldValue)
            if (undoStack.size > 50) undoStack.removeAt(0)
            redoStack.clear()
        }
        textFieldValue = newValue
    }

    fun loadDirectory(treeUri: Uri, pushToStack: Boolean = true) {
        scope.launch {
            isLoadingFiles = true
            val files = withContext(Dispatchers.IO) {
                getFilesInFolder(context, treeUri)
            }
            folderFiles = files
            if (pushToStack) {
                folderStack = folderStack + treeUri
            }
            isLoadingFiles = false
        }
    }

    val openFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            scope.launch {
                val content = withContext(Dispatchers.IO) { readTextFromUri(context, it) }
                currentFileUri = it
                currentFileName = DocumentFile.fromSingleUri(context, it)?.name ?: "Untitled.txt"
                undoStack.clear()
                redoStack.clear()
                textFieldValue = TextFieldValue(content)
            }
        }
    }

    val createFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        uri?.let {
            scope.launch {
                val success = withContext(Dispatchers.IO) {
                    writeTextToUri(context, it, textFieldValue.text)
                }
                if (success) {
                    currentFileUri = it
                    currentFileName = DocumentFile.fromSingleUri(context, it)?.name ?: "NewFile.txt"
                    Toast.makeText(context, "บันทึกไฟล์สำเร็จ", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "บันทึกไฟล์ไม่สำเร็จ", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val openFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        treeUri?.let {
            try {
                val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(it, takeFlags)
            } catch (_: Exception) { }

            context.getSharedPreferences("editor", Context.MODE_PRIVATE)
                .edit()
                .putString("last_tree_uri", it.toString())
                .apply()

            folderStack = emptyList()
            loadDirectory(it, pushToStack = true)
            scope.launch { drawerState.open() }
        }
    }

    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("editor", Context.MODE_PRIVATE)
        val saved = prefs.getString("saved_text", "") ?: ""
        textFieldValue = TextFieldValue(saved)

        val lastTreeUriStr = prefs.getString("last_tree_uri", null)
        if (!lastTreeUriStr.isNullOrEmpty()) {
            try {
                val uri = Uri.parse(lastTreeUriStr)
                loadDirectory(uri, pushToStack = true)
            } catch (_: Exception) { }
        }
    }

    LaunchedEffect(textFieldValue.text, currentFileUri) {
        if (currentFileUri == null) {
            delay(800)
            context.getSharedPreferences("editor", Context.MODE_PRIVATE)
                .edit()
                .putString("saved_text", textFieldValue.text)
                .apply()
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(modifier = Modifier.width(300.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Explorer",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    IconButton(onClick = { openFolderLauncher.launch(null) }) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "เลือกโฟลเดอร์")
                    }
                }
                HorizontalDivider()

                if (folderStack.size > 1) {
                    ListItem(
                        headlineContent = { Text(".. (ย้อนกลับ)") },
                        leadingContent = {
                            Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                        },
                        modifier = Modifier.clickable {
                            val newStack = folderStack.dropLast(1)
                            folderStack = newStack
                            loadDirectory(newStack.last(), pushToStack = false)
                        }
                    )
                    HorizontalDivider()
                }

                if (isLoadingFiles) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (folderFiles.isEmpty() && !isLoadingFiles) {
                    Text(
                        text = "ยังไม่ได้เปิดโฟลเดอร์ - กดไอคอนโฟลเดอร์ด้านบนเพื่อเลือกโปรเจกต์",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(folderFiles, key = { it.uri.toString() }) { file ->
                            ListItem(
                                headlineContent = {
                                    Text(
                                        text = file.name ?: "Unnamed",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingContent = {
                                    Icon(
                                        imageVector = if (file.isDirectory) Icons.Default.Folder else Icons.Default.Description,
                                        contentDescription = null,
                                        tint = if (file.isDirectory) Color(0xFFFFCA28) else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                modifier = Modifier.clickable {
                                    if (file.isDirectory) {
                                        loadDirectory(file.uri, pushToStack = true)
                                    } else {
                                        scope.launch {
                                            val content = withContext(Dispatchers.IO) {
                                                readTextFromUri(context, file.uri)
                                            }
                                            currentFileUri = file.uri
                                            currentFileName = file.name ?: "Unknown"
                                            undoStack.clear()
                                            redoStack.clear()
                                            textFieldValue = TextFieldValue(content)
                                            drawerState.close()
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = currentFileName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Explorer")
                        }
                    },
                    actions = {
                        IconButton(onClick = {
                            val uri = currentFileUri
                            if (uri != null) {
                                scope.launch {
                                    val success = withContext(Dispatchers.IO) {
                                        writeTextToUri(context, uri, textFieldValue.text)
                                    }
                                    if (success) {
                                        Toast.makeText(context, "บันทึก $currentFileName แล้ว", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "บันทึกไม่สำเร็จ", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            } else {
                                createFileLauncher.launch("Untitled.txt")
                            }
                        }) {
                            Icon(Icons.Default.Save, contentDescription = "บันทึก")
                        }

                        IconButton(
                            onClick = {
                                if (undoStack.isNotEmpty()) {
                                    redoStack.add(textFieldValue)
                                    textFieldValue = undoStack.removeAt(undoStack.lastIndex)
                                }
                            },
                            enabled = undoStack.isNotEmpty()
                        ) {
                            Icon(Icons.Default.Undo, contentDescription = "Undo")
                        }

                        IconButton(
                            onClick = {
                                if (redoStack.isNotEmpty()) {
                                    undoStack.add(textFieldValue)
                                    textFieldValue = redoStack.removeAt(redoStack.lastIndex)
                                }
                            },
                            enabled = redoStack.isNotEmpty()
                        ) {
                            Icon(Icons.Default.Redo, contentDescription = "Redo")
                        }

                        IconButton(onClick = { showSearchPanel = !showSearchPanel }) {
                            Icon(
                                imageVector = if (showSearchPanel) Icons.Default.Close else Icons.Default.Search,
                                contentDescription = "Toggle Search"
                            )
                        }

                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "เมนูเพิ่มเติม")
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("ไฟล์ใหม่ (New)") },
                                    leadingIcon = { Icon(Icons.Default.NoteAdd, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        currentFileUri = null
                                        currentFileName = "Ko Editor"
                                        undoStack.clear()
                                        redoStack.clear()
                                        textFieldValue = TextFieldValue("")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("เปิดไฟล์ (Open File)") },
                                    leadingIcon = { Icon(Icons.Default.FileOpen, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        openFileLauncher.launch(arrayOf("*/*"))
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("เปิดโฟลเดอร์ (Open Folder)") },
                                    leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        openFolderLauncher.launch(null)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("บันทึกเป็น (Save As)") },
                                    leadingIcon = { Icon(Icons.Default.SaveAs, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        val suggestedName = if (currentFileName == "Ko Editor") "Untitled.txt" else currentFileName
                                        createFileLauncher.launch(suggestedName)
                                    }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("วางทับที่เลือก (Paste)") },
                                    leadingIcon = { Icon(Icons.Default.ContentPaste, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        val clipText = clipboard.primaryClip?.getItemAt(0)?.text?.toString()
                                        if (!clipText.isNullOrEmpty()) {
                                            val currentText = textFieldValue.text
                                            val start = textFieldValue.selection.min
                                            val end = textFieldValue.selection.max
                                            val newText = currentText.replaceRange(start, end, clipText)
                                            val newCursor = start + clipText.length
                                            updateTextWithHistory(TextFieldValue(newText, TextRange(newCursor)))
                                        } else {
                                            Toast.makeText(context, "ไม่มีข้อความในคลิปบอร์ด", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                            }
                        }
                    }
                )
            }
        ) { paddingValues ->
            Column(
                modifier = Modifier
                    .padding(paddingValues)
                    .fillMaxSize()
            ) {
                if (showSearchPanel) {
                    SearchAndReplacePanel(
                        searchQuery = searchQuery,
                        onSearchChange = { searchQuery = it },
                        replaceQuery = replaceQuery,
                        onReplaceChange = { replaceQuery = it },
                        onFindNext = {
                            if (searchQuery.isNotEmpty()) {
                                val fullText = textFieldValue.text
                                val startSearch = textFieldValue.selection.max
                                var foundIndex = fullText.indexOf(searchQuery, startSearch, ignoreCase = true)
                                if (foundIndex == -1 && startSearch > 0) {
                                    foundIndex = fullText.indexOf(searchQuery, 0, ignoreCase = true)
                                }
                                if (foundIndex >= 0) {
                                    textFieldValue = textFieldValue.copy(
                                        selection = TextRange(foundIndex, foundIndex + searchQuery.length)
                                    )
                                } else {
                                    Toast.makeText(context, "ไม่พบคำค้นหา", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        onReplaceSingle = {
                            if (searchQuery.isNotEmpty()) {
                                val start = textFieldValue.selection.min
                                val end = textFieldValue.selection.max
                                val selected = textFieldValue.text.substring(start, end)
                                if (selected.equals(searchQuery, ignoreCase = true)) {
                                    val newText = textFieldValue.text.replaceRange(start, end, replaceQuery)
                                    updateTextWithHistory(
                                        TextFieldValue(newText, TextRange(start + replaceQuery.length))
                                    )
                                }
                            }
                        },
                        onReplaceAll = {
                            if (searchQuery.isNotEmpty()) {
                                val newText = textFieldValue.text.replace(searchQuery, replaceQuery, ignoreCase = true)
                                updateTextWithHistory(TextFieldValue(newText))
                            }
                        },
                        onClose = {
                            showSearchPanel = false
                            searchQuery = ""
                            replaceQuery = ""
                        }
                    )
                }

                OutlinedTextField(
                    value = textFieldValue,
                    onValueChange = { updateTextWithHistory(it) },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValue)
                        .verticalScroll(rememberScrollState()),
                    placeholder = { Text("เริ่มพิมพ์ข้อความหรือเปิดไฟล์โค้ดที่นี่...") },
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 15.sp
                    ),
                    visualTransformation = HighlightSearchTransformation(if (showSearchPanel) searchQuery else "")
                )
            }
        }
    }
}

fun readTextFromUri(context: Context, uri: Uri): String {
    return try {
        context.contentResolver.openInputStream(uri)?.use { inputStream ->
            inputStream.bufferedReader().readText()
        } ?: ""
    } catch (e: Exception) {
        "Error reading file: ${e.message}"
    }
}

fun writeTextToUri(context: Context, uri: Uri, text: String): Boolean {
    return try {
        context.contentResolver.openOutputStream(uri, "wt")?.use { outputStream ->
            outputStream.write(text.toByteArray())
        }
        true
    } catch (e: Exception) {
        false
    }
}

fun getFilesInFolder(context: Context, treeUri: Uri): List<DocumentFile> {
    val rootFolder = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
    return rootFolder.listFiles().sortedWith(
        compareBy({ !it.isDirectory }, { it.name?.lowercase() })
    )
}

class HighlightSearchTransformation(private val query: String) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        if (query.isEmpty()) return TransformedText(text, OffsetMapping.Identity)

        val annotated = buildAnnotatedString {
            append(text.text)
            var index = text.text.indexOf(query, 0, ignoreCase = true)
            while (index >= 0) {
                addStyle(
                    style = SpanStyle(background = Color(0xFFFFD600), color = Color.Black),
                    start = index,
                    end = index + query.length
                )
                index = text.text.indexOf(query, index + query.length, ignoreCase = true)
            }
        }
        return TransformedText(annotated, OffsetMapping.Identity)
    }
}

@Composable
fun SearchAndReplacePanel(
    searchQuery: String,
    onSearchChange: (String) -> Unit,
    replaceQuery: String,
    onReplaceChange: (String) -> Unit,
    onFindNext: () -> Unit,
    onReplaceSingle: () -> Unit,
    onReplaceAll: () -> Unit,
    onClose: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                label = { Text("คำที่ต้องการค้นหา") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = replaceQuery,
                onValueChange = onReplaceChange,
                label = { Text("แทนที่ด้วย") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = onClose) {
                    Text("ปิด")
                }
                Row {
                    OutlinedButton(onClick = onFindNext) {
                        Text("ถัดไป")
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    OutlinedButton(onClick = onReplaceSingle) {
                        Text("ทับ")
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Button(onClick = onReplaceAll) {
                        Text("ทั้งหมด")
                    }
                }
            }
        }
    }
}
