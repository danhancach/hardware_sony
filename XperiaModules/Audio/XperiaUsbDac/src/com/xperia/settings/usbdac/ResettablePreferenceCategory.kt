/*
 * Copyright (C) 2027 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.usbdac

import android.content.Context
import android.util.AttributeSet
import android.widget.ImageButton
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceViewHolder

class ResettablePreferenceCategory @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : PreferenceCategory(context, attrs) {

    var onResetClick: (() -> Unit)? = null

    var resetEnabled: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                notifyChanged()
            }
        }

    init {
        layoutResource = R.layout.pref_category_with_reset
    }

    override fun onBindViewHolder(holder: PreferenceViewHolder) {
        super.onBindViewHolder(holder)
        val button = holder.findViewById(R.id.usb_dac_category_reset) as? ImageButton ?: return
        button.isEnabled = resetEnabled
        button.alpha = if (resetEnabled) 1.0f else 0.38f
        button.setOnClickListener {
            onResetClick?.invoke()
        }
    }
}
