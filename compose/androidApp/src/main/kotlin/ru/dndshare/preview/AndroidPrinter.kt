package ru.dndshare.preview

import android.app.Activity
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient

/** A detached renderer for static, escaped local markup. No JavaScript, files, or network access. */
internal class AndroidPrinter(private val activity: Activity) : SheetPrinter {
    private var loading: WebView? = null

    override fun print(title: String, document: String) {
        check(loading == null && !activity.isFinishing && !activity.isDestroyed)
        val manager = checkNotNull(activity.getSystemService(PrintManager::class.java))
        val label = title.take(96).ifBlank { "DnD Share" }
        val renderer = WebView(activity)
        loading = renderer
        renderer.settings.apply {
            blockNetworkLoads = true
            allowContentAccess = false
            allowFileAccess = false
            javaScriptEnabled = false
        }
        renderer.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                if (loading !== view) return
                loading = null
                if (activity.isDestroyed || activity.isFinishing) {
                    view.destroy()
                    return
                }
                val adapter = StaticDocument(view, view.createPrintDocumentAdapter(label))
                val attributes = PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build()
                runCatching { manager.print(label, adapter, attributes) }.onFailure { view.destroy() }
            }
        }
        renderer.loadDataWithBaseURL(null, document, "text/html", "UTF-8", null)
    }

    fun close() { loading?.destroy(); loading = null }
}

private class StaticDocument(private val renderer: WebView, private val delegate: PrintDocumentAdapter) :
    PrintDocumentAdapter() {
    override fun onStart() = delegate.onStart()
    override fun onLayout(
        old: PrintAttributes?, new: PrintAttributes, signal: CancellationSignal,
        callback: LayoutResultCallback, extras: Bundle?,
    ) = delegate.onLayout(old, new, signal, callback, extras)

    override fun onWrite(
        pages: Array<out PageRange>, destination: ParcelFileDescriptor, signal: CancellationSignal,
        callback: WriteResultCallback,
    ) = delegate.onWrite(pages, destination, signal, callback)

    override fun onFinish() {
        try { delegate.onFinish() } finally { renderer.destroy() }
    }
}
