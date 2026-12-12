// SPDX-License-Identifier: GPL-3.0-or-later
package com.limelight.desktop.streaming

import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.SystemFlavorMap
import java.io.ByteArrayInputStream

internal fun clipboardSelection(text: String, sensitive: Boolean): StringSelection =
    if (sensitive) SensitiveClipboardSelection(text) else StringSelection(text)

/** Linux clipboard managers may honour the password-manager hint; it is not an access control. */
private class SensitiveClipboardSelection(text: String) : StringSelection(text) {
    override fun getTransferDataFlavors(): Array<DataFlavor> = super.getTransferDataFlavors() + hint

    override fun isDataFlavorSupported(flavor: DataFlavor): Boolean =
        flavor == hint || super.isDataFlavorSupported(flavor)

    override fun getTransferData(flavor: DataFlavor): Any =
        if (flavor == hint) ByteArrayInputStream("secret".toByteArray(Charsets.US_ASCII)) else super.getTransferData(flavor)

    private companion object {
        val hint = DataFlavor("application/x-delos-sensitive-clipboard;class=java.io.InputStream").also {
            (SystemFlavorMap.getDefaultFlavorMap() as SystemFlavorMap).addUnencodedNativeForFlavor(it, "x-kde-passwordManagerHint")
        }
    }
}
