package com.lin0721.linmusic.desktop.platform

import com.lin0721.linmusic.desktop.app.findDisplayableDialogFont
import com.lin0721.linmusic.desktop.platform.linux.PortalFileChooser
import com.lin0721.linmusic.desktop.platform.linux.PortalFileChooserResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.FilenameFilter
import java.lang.reflect.InvocationTargetException
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.UIManager

// 文件名可能是日文，样本带上假名
private const val CJK_SAMPLE = "选择文件夹打开保存取消音楽あア"

private val FILE_CHOOSER_FONT_KEYS = listOf(
    "Label.font", "Button.font", "ToggleButton.font", "List.font", "TextField.font", "ComboBox.font",
    "ToolTip.font", "Table.font", "TableHeader.font", "FileChooser.listFont", "PopupMenu.font", "MenuItem.font", "Menu.font"
)

// 系统选择框会开启嵌套事件循环：在协程或点击回调里直接阻塞，会让正在执行的协程被重入而崩溃。
// 先挂起到 IO 线程，再交给界面线程弹出，弹窗期间协程保持挂起。
private suspend fun <T> onEventThread(block: () -> T): T = withContext(Dispatchers.IO) {
    var result: Any? = null
    try {
        SwingUtilities.invokeAndWait { result = block() }
    } catch (e: InvocationTargetException) {
        throw e.cause ?: e
    }
    @Suppress("UNCHECKED_CAST")
    result as T
}

internal fun parseFileFilterExtensions(filter: String): Set<String> = filter
    .split(';', ',')
    .mapNotNull { token ->
        val cleaned = token.trim().lowercase()
        when {
            cleaned.isEmpty() || cleaned == "*" || cleaned == "*.*" -> null
            cleaned.startsWith("*.") -> cleaned.removePrefix("*.").takeIf { it.isNotEmpty() }
            cleaned.startsWith(".") -> cleaned.removePrefix(".").takeIf { it.isNotEmpty() }
            else -> cleaned
        }
    }
    .toSet()

private fun isLinuxOs(): Boolean = System.getProperty("os.name").orEmpty().startsWith("Linux", ignoreCase = true)

private fun FileDialog.applyFilter(filter: String) {
    if (File.separatorChar == '/') {
        val extensions = parseFileFilterExtensions(filter)
        if (extensions.isNotEmpty()) {
            filenameFilter = FilenameFilter { directory, name ->
                val ext = name.substringAfterLast('.', "").lowercase()
                ext in extensions || File(directory, name).isDirectory
            }
        }
    } else {
        // Windows 原生对话框把 file 当作过滤模式
        file = filter
    }
}

private fun xdgOpen(target: String): Boolean = try {
    ProcessBuilder("xdg-open", target)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start()
    true
} catch (_: Exception) {
    false
}

// 返回 null 表示系统选择框不可用，改用自带弹窗；用户取消时为空列表
private suspend fun chooseWithPortal(block: suspend PortalFileChooser.() -> PortalFileChooserResult): List<File>? {
    if (!isLinuxOs()) return null
    return when (val result = PortalFileChooser.block()) {
        is PortalFileChooserResult.Selected -> result.files
        PortalFileChooserResult.Cancelled -> emptyList()
        PortalFileChooserResult.Unavailable -> null
    }
}

private fun applyFileChooserFont(title: String) {
    val base = UIManager.getFont("Label.font") ?: return
    val font = findDisplayableDialogFont(title + CJK_SAMPLE, base) ?: findDisplayableDialogFont(title, base) ?: return
    FILE_CHOOSER_FONT_KEYS.forEach { UIManager.put(it, font) }
}

// 取消返回 null
suspend fun chooseDirectory(initial: File, title: String): File? {
    chooseWithPortal { chooseDirectory(initial, title) }?.let { return it.firstOrNull() }
    return onEventThread {
        if (isLinuxOs()) applyFileChooserFont(title)
        val chooser = JFileChooser(initial.takeIf { it.isDirectory }).apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            dialogTitle = title
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
    }
}

// filter 形如 "*.js;*.zip"；取消返回 null
suspend fun chooseFile(title: String, filter: String): File? {
    chooseWithPortal { chooseFiles(title, filter, multiple = false) }?.let { return it.firstOrNull() }
    return onEventThread {
        val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD).apply {
            applyFilter(filter)
            isVisible = true
        }
        dialog.file?.let { File(dialog.directory.orEmpty(), it) }
    }
}

// 在系统文件管理器中定位文件；Windows 直接选中，其他平台打开所在文件夹
fun revealInFileManager(file: File): Boolean = try {
    when {
        !file.exists() -> false
        File.separatorChar == '\\' -> {
            ProcessBuilder("explorer.exe", "/select,${file.absolutePath}").start()
            true
        }
        Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE_FILE_DIR) -> {
            Desktop.getDesktop().browseFileDirectory(file)
            true
        }
        Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN) -> {
            Desktop.getDesktop().open(file.parentFile ?: file)
            true
        }
        isLinuxOs() -> xdgOpen((file.parentFile ?: file).absolutePath)
        else -> false
    }
} catch (_: Exception) {
    if (file.exists() && isLinuxOs()) xdgOpen((file.parentFile ?: file).absolutePath) else false
}

// 多选版本；取消返回空列表
suspend fun chooseFiles(title: String, filter: String): List<File> {
    chooseWithPortal { chooseFiles(title, filter, multiple = true) }?.let { return it }
    return onEventThread {
        val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD).apply {
            isMultipleMode = true
            applyFilter(filter)
            isVisible = true
        }
        dialog.files?.toList().orEmpty()
    }
}

internal fun ensureFileExtension(file: File, extension: String): File =
    if (file.name.endsWith(".$extension", ignoreCase = true)) file else File(file.parentFile, "${file.name}.$extension")

// 另存为；未带扩展名时补上 extension；取消返回 null
suspend fun chooseSaveFile(title: String, defaultName: String, extension: String): File? {
    chooseWithPortal { chooseSaveFile(title, defaultName) }
        ?.let { files -> return files.firstOrNull()?.let { ensureFileExtension(it, extension) } }
    return onEventThread {
        val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE).apply {
            file = defaultName
            isVisible = true
        }
        dialog.file?.let { ensureFileExtension(File(dialog.directory.orEmpty(), it), extension) }
    }
}
