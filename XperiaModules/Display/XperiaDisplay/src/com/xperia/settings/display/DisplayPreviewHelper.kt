/*
 * Copyright (C) 2024-2026 XperiaLabs Project
 * SPDX-License-Identifier: Apache-2.0
 */

package com.xperia.settings.display

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Bundle
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView

import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2

import com.android.settingslib.widget.LayoutPreference

import com.xperia.settings.display.R

class DisplayPreviewHelper private constructor(
    private val context: Context,
    private val previewHost: PreviewHost,
    private val pageCount: Int,
    private val dotIndicators: Array<ImageView?>,
) {
    // Nang cap len ViewPager2 thay cho ViewPager1 cu
    val viewPager: ViewPager2 = previewHost.findViewById(R.id.viewpager)

    private var isResumed = false
    private var userRequestedPlay = false
    private var mediaPlayer: MediaPlayer? = null
    private var videoSurface: Surface? = null
    private var videoTextureView: TextureView? = null
    private var playPauseButton: ImageButton? = null
    private var isPrepared = false
    private var videoWidth = 1280
    private var videoHeight = 720

    fun restorePageIndex(savedInstanceState: Bundle?) {
        val pageIndex = (savedInstanceState?.getInt(PAGE_VIEWER_SELECTION_INDEX, 0) ?: 0)
            .coerceIn(0, pageCount - 1)
        viewPager.setCurrentItem(pageIndex, false)
        updateIndicator(pageIndex)
    }

    fun savePageIndex(outState: Bundle) {
        outState.putInt(PAGE_VIEWER_SELECTION_INDEX, viewPager.currentItem)
    }

    fun showDemoVideoPage() {
        if (viewPager.currentItem != DEMO_VIDEO_PAGE_INDEX) {
            viewPager.setCurrentItem(DEMO_VIDEO_PAGE_INDEX, true)
        }
    }

    fun onResume() {
        isResumed = true
        syncPlaybackState()
    }

    fun onPause() {
        isResumed = false
        pauseVideo(resetUserIntent = true)
    }

    fun release() {
        isResumed = false
        userRequestedPlay = false
        releasePlayer()
        videoTextureView?.surfaceTextureListener = null
        videoTextureView = null
        playPauseButton = null
    }

    private fun attachDemoVideoPage(pageView: View) {
        val container = pageView.findViewById<View>(R.id.xreality_demo_container)
        val textureView = pageView.findViewById<TextureView>(R.id.xreality_demo_video) ?: return
        val controlBtn = pageView.findViewById<ImageButton>(R.id.xreality_demo_play_pause)

        playPauseButton = controlBtn
        val clickToggle = View.OnClickListener { togglePlayback() }
        container?.setOnClickListener(clickToggle)
        controlBtn?.setOnClickListener(clickToggle)
        updateControlButton(mediaPlayer?.isPlaying == true)

        if (videoTextureView === textureView) {
            syncPlaybackState()
            return
        }

        videoTextureView?.surfaceTextureListener = null
        videoTextureView = textureView

        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                preparePlayer(surface, width, height)
            }

            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                applyCenterCropTransform(textureView, width, height)
            }

            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                releasePlayer()
                return true
            }

            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
        }

        if (textureView.isAvailable) {
            textureView.surfaceTexture?.let { st ->
                preparePlayer(st, textureView.width, textureView.height)
            }
        }
    }

    private fun togglePlayback() {
        val player = mediaPlayer
        if (player != null && isPrepared && player.isPlaying) {
            pauseVideo(resetUserIntent = true)
            return
        }
        userRequestedPlay = true
        if (player != null && isPrepared) {
            if (isResumed && viewPager.currentItem == DEMO_VIDEO_PAGE_INDEX) {
                player.start()
                updateControlButton(true)
            }
        } else {
            val tv = videoTextureView
            if (tv != null && tv.isAvailable) {
                tv.surfaceTexture?.let { preparePlayer(it, tv.width, tv.height) }
            }
        }
    }

    private fun preparePlayer(surfaceTexture: SurfaceTexture, viewWidth: Int, viewHeight: Int) {
        releasePlayer()
        val surface = Surface(surfaceTexture)
        videoSurface = surface

        val player = MediaPlayer()
        mediaPlayer = player
        isPrepared = false

        try {
            context.resources.openRawResourceFd(R.raw.samplevideo).use { afd ->
                player.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            player.setSurface(surface)
            player.isLooping = true
            player.setVolume(0f, 0f)
            player.setOnVideoSizeChangedListener { _, width, height ->
                if (width > 0 && height > 0) {
                    videoWidth = width
                    videoHeight = height
                    videoTextureView?.let { tv ->
                        applyCenterCropTransform(tv, tv.width, tv.height)
                    }
                }
            }
            player.setOnPreparedListener { mp ->
                isPrepared = true
                videoTextureView?.let { tv ->
                    applyCenterCropTransform(
                        tv,
                        tv.width.takeIf { it > 0 } ?: viewWidth,
                        tv.height.takeIf { it > 0 } ?: viewHeight,
                    )
                }
                // Nhay den frame dau tien de hien anh cho khi chua bam Play
                mp.seekTo(1)
                if (userRequestedPlay && isResumed && viewPager.currentItem == DEMO_VIDEO_PAGE_INDEX) {
                    mp.start()
                    updateControlButton(true)
                } else {
                    updateControlButton(false)
                }
            }
            player.setOnErrorListener { _, what, extra ->
                Log.w(TAG, "Loi phat video demo X1: what=$what extra=$extra")
                userRequestedPlay = false
                updateControlButton(false)
                releasePlayer()
                true
            }
            player.prepareAsync()
        } catch (e: Exception) {
            Log.w(TAG, "Khong mo duoc R.raw.samplevideo", e)
            userRequestedPlay = false
            updateControlButton(false)
            releasePlayer()
        }
    }

    private fun syncPlaybackState() {
        val player = mediaPlayer ?: run {
            val tv = videoTextureView
            if (viewPager.currentItem == DEMO_VIDEO_PAGE_INDEX && tv != null && tv.isAvailable) {
                tv.surfaceTexture?.let { preparePlayer(it, tv.width, tv.height) }
            }
            updateControlButton(false)
            return
        }
        if (!isPrepared) {
            updateControlButton(false)
            return
        }
        if (userRequestedPlay && isResumed && viewPager.currentItem == DEMO_VIDEO_PAGE_INDEX) {
            if (!player.isPlaying) {
                player.start()
            }
            updateControlButton(true)
        } else {
            pauseVideo(resetUserIntent = viewPager.currentItem != DEMO_VIDEO_PAGE_INDEX || !isResumed)
        }
    }

    private fun pauseVideo(resetUserIntent: Boolean) {
        if (resetUserIntent) {
            userRequestedPlay = false
        }
        val player = mediaPlayer
        if (player != null && isPrepared && player.isPlaying) {
            player.pause()
        }
        updateControlButton(false)
    }

    private fun updateControlButton(playing: Boolean) {
        val btn = playPauseButton ?: return
        val lp = btn.layoutParams as? FrameLayout.LayoutParams
        if (playing) {
            btn.setImageResource(R.drawable.ic_video_pause)
            btn.contentDescription = context.getString(R.string.xreality_video_pause)
            btn.alpha = 0.78f
            if (lp != null) {
                val marginPx = (12 * context.resources.displayMetrics.density).toInt()
                lp.gravity = Gravity.BOTTOM or Gravity.END
                lp.setMargins(0, 0, marginPx, marginPx)
                btn.layoutParams = lp
            }
        } else {
            btn.setImageResource(R.drawable.ic_video_play)
            btn.contentDescription = context.getString(R.string.xreality_video_play)
            btn.alpha = 1f
            if (lp != null) {
                lp.gravity = Gravity.CENTER
                lp.setMargins(0, 0, 0, 0)
                btn.layoutParams = lp
            }
        }
    }

    private fun releasePlayer() {
        isPrepared = false
        try {
            mediaPlayer?.reset()
        } catch (_: IllegalStateException) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        videoSurface?.release()
        videoSurface = null
        updateControlButton(false)
    }

    private fun applyCenterCropTransform(
        textureView: TextureView,
        viewWidth: Int,
        viewHeight: Int,
    ) {
        if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return
        val viewRatio = viewWidth.toFloat() / viewHeight.toFloat()
        val videoRatio = videoWidth.toFloat() / videoHeight.toFloat()
        val scaleX: Float
        val scaleY: Float
        if (videoRatio > viewRatio) {
            scaleX = videoRatio / viewRatio
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewRatio / videoRatio
        }
        val matrix = Matrix()
        matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
        textureView.setTransform(matrix)
    }

    private fun updateIndicator(position: Int) {
        for (i in dotIndicators.indices) {
            if (position == i) {
                dotIndicators[i]?.setBackgroundResource(R.drawable.ic_creator_mode_indicator_focused)
            } else {
                dotIndicators[i]?.setBackgroundResource(R.drawable.ic_creator_mode_indicator_unfocused)
            }
        }

        val arrowPrevious = previewHost.findViewById<View>(R.id.arrow_previous)
        val arrowNext = previewHost.findViewById<View>(R.id.arrow_next)
        when (position) {
            0 -> {
                arrowPrevious?.visibility = View.INVISIBLE
                arrowNext?.visibility = View.VISIBLE
            }
            pageCount - 1 -> {
                arrowPrevious?.visibility = View.VISIBLE
                arrowNext?.visibility = View.INVISIBLE
            }
            else -> {
                arrowPrevious?.visibility = View.VISIBLE
                arrowNext?.visibility = View.VISIBLE
            }
        }
    }

    companion object {
        private const val TAG = "DisplayPreviewHelper"
        private const val PAGE_VIEWER_SELECTION_INDEX = "page_viewer_selection_index"
        private const val DEMO_VIDEO_PAGE_INDEX = 2

        fun setup(
            previewRoot: View,
            layoutInflater: LayoutInflater,
            context: Context,
        ): DisplayPreviewHelper {
            return setup(ViewPreviewHost(previewRoot), layoutInflater, context)
        }

        fun setup(
            preview: LayoutPreference,
            layoutInflater: LayoutInflater,
            context: Context,
        ): DisplayPreviewHelper {
            return setup(LayoutPreferencePreviewHost(preview), layoutInflater, context)
        }

        private fun setup(
            previewHost: PreviewHost,
            layoutInflater: LayoutInflater,
            context: Context,
        ): DisplayPreviewHelper {
            val pageLayouts = arrayListOf(
                R.layout.creator_mode_view1,
                R.layout.creator_mode_view2,
                R.layout.creator_mode_view3,
            )

            val viewPager = previewHost.findViewById<ViewPager2>(R.id.viewpager)

            previewHost.findViewById<View>(R.id.arrow_previous)?.setOnClickListener {
                if (viewPager.currentItem > 0) {
                    viewPager.setCurrentItem(viewPager.currentItem - 1, true)
                }
            }
            previewHost.findViewById<View>(R.id.arrow_next)?.setOnClickListener {
                if (viewPager.currentItem < pageLayouts.size - 1) {
                    viewPager.setCurrentItem(viewPager.currentItem + 1, true)
                }
            }

            // Su dung dimen dp chuan hoa, khong dung pixel cung
            val dotSize = context.resources.getDimensionPixelSize(R.dimen.creator_mode_dot_size)
            val dotMargin = context.resources.getDimensionPixelSize(R.dimen.creator_mode_dot_margin)

            val viewGroup = previewHost.findViewById<ViewGroup>(R.id.viewGroup)
            viewGroup.removeAllViews()
            val dotIndicators = arrayOfNulls<ImageView>(pageLayouts.size)
            for (i in pageLayouts.indices) {
                val imageView = ImageView(context)
                val lp = ViewGroup.MarginLayoutParams(dotSize, dotSize)
                lp.setMargins(dotMargin, 0, dotMargin, 0)
                imageView.layoutParams = lp
                dotIndicators[i] = imageView
                viewGroup.addView(dotIndicators[i])
            }

            val helper = DisplayPreviewHelper(context.applicationContext, previewHost, pageLayouts.size, dotIndicators)
            viewPager.adapter = ColorPagerAdapter(pageLayouts) { pageView ->
                helper.attachDemoVideoPage(pageView)
            }
            viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
                override fun onPageSelected(position: Int) {
                    super.onPageSelected(position)
                    helper.updateIndicator(position)
                    helper.syncPlaybackState()
                }
            })

            helper.updateIndicator(viewPager.currentItem)
            return helper
        }
    }

    private interface PreviewHost {
        fun <T : View> findViewById(id: Int): T
    }

    private class ViewPreviewHost(private val root: View) : PreviewHost {
        @Suppress("UNCHECKED_CAST")
        override fun <T : View> findViewById(id: Int): T = root.findViewById(id)
    }

    private class LayoutPreferencePreviewHost(
        private val preview: LayoutPreference,
    ) : PreviewHost {
        override fun <T : View> findViewById(id: Int): T = preview.findViewById(id)
    }

    // Adapter RecyclerView cho ViewPager2
    private class ColorPagerAdapter(
        private val pageLayouts: List<Int>,
        private val onDemoVideoBound: (View) -> Unit,
    ) : RecyclerView.Adapter<ColorPagerAdapter.PageViewHolder>() {

        class PageViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(pageLayouts[viewType], parent, false)
            return PageViewHolder(view)
        }

        override fun onBindViewHolder(holder: PageViewHolder, position: Int) {
            val descriptionRes = when (position) {
                0 -> R.string.creator_mode_content_description
                1 -> R.string.xreality_mode_content_description
                else -> R.string.xreality_video_demo_content_description
            }
            holder.itemView.contentDescription = holder.itemView.context.getString(descriptionRes)
            if (position == DEMO_VIDEO_PAGE_INDEX) {
                onDemoVideoBound(holder.itemView)
            }
        }

        override fun getItemCount(): Int = pageLayouts.size

        override fun getItemViewType(position: Int): Int = position
    }
}
