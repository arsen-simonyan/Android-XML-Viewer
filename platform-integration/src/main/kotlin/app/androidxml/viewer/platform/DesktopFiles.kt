package app.androidxml.viewer.platform

import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.awt.image.BufferedImage
import java.io.Closeable
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.filechooser.FileNameExtensionFilter

fun chooseDocuments(parent: Frame): List<File> = FileDialog(parent, "Open XML or SVG", FileDialog.LOAD).run {
    try {
        isMultipleMode = true
        isVisible = true
        files.toList()
    } finally {
        dispose()
    }
}

fun chooseDirectory(parent: Frame, title: String, initial: File?): File? = JFileChooser(initial).run {
    dialogTitle = title
    fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
    if (showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) selectedFile else null
}

fun chooseExport(parent: Frame, name: String, extension: String): File? = JFileChooser().run {
    dialogTitle = "Export ${extension.uppercase()}"
    fileFilter = FileNameExtensionFilter("${extension.uppercase()} files", extension)
    selectedFile = File("$name.$extension")
    if (showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return@run null
    val target = selectedFile.let { if (it.extension.equals(extension, true)) it else File(it.parentFile, "${it.name}.$extension") }
    if (!target.exists() || javax.swing.JOptionPane.showConfirmDialog(
            parent, "Replace ${target.name}?", dialogTitle, javax.swing.JOptionPane.YES_NO_OPTION,
        ) == javax.swing.JOptionPane.YES_OPTION
    ) target else null
}

fun registerDesktopFiles(frame: Frame, open: (List<File>) -> Unit): Closeable {
    val previous = frame.dropTarget
    val desktop = if (Desktop.isDesktopSupported()) Desktop.getDesktop() else null
    val receivesOpen = desktop?.isSupported(Desktop.Action.APP_OPEN_FILE) == true
    if (receivesOpen) desktop.setOpenFileHandler { event -> SwingUtilities.invokeLater { open(event.files) } }
    frame.dropTarget = DropTarget(frame, object : DropTargetAdapter() {
        override fun drop(event: DropTargetDropEvent) {
            if (!event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                event.rejectDrop()
                return
            }
            event.acceptDrop(DnDConstants.ACTION_COPY)
            val files = runCatching {
                (event.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>)
                    .orEmpty().filterIsInstance<File>()
            }.getOrDefault(emptyList())
            event.dropComplete(files.isNotEmpty())
            if (files.isNotEmpty()) SwingUtilities.invokeLater { open(files) }
        }
    })
    return Closeable {
        frame.dropTarget = previous
        if (receivesOpen) desktop.setOpenFileHandler(null)
    }
}

fun copyImage(image: BufferedImage) {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(object : Transferable {
        override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
        override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
        override fun getTransferData(flavor: DataFlavor): Any {
            if (!isDataFlavorSupported(flavor)) throw java.awt.datatransfer.UnsupportedFlavorException(flavor)
            return image
        }
    }, null)
}
