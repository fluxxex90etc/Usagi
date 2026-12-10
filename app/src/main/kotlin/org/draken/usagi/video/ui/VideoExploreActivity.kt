package org.draken.usagi.video.ui

import android.os.Bundle
import android.view.View
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import dagger.hilt.android.AndroidEntryPoint
import org.draken.usagi.R
import org.draken.usagi.core.ui.BaseActivity
import org.draken.usagi.databinding.ActivityVideoExploreBinding

/**
 * Temporary host for [VideoExploreFragment] (B4).
 *
 * Reached from Settings → Video (beta) until B6 adds the bottom-nav tab;
 * the fragment itself is the browse UI and is reused unchanged by B6.
 */
@AndroidEntryPoint
class VideoExploreActivity : BaseActivity<ActivityVideoExploreBinding>() {

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContentView(ActivityVideoExploreBinding.inflate(layoutInflater))
		setDisplayHomeAsUp(isEnabled = true, showUpAsClose = false)
		title = getString(R.string.video)
		if (savedInstanceState == null) {
			supportFragmentManager.beginTransaction()
				.replace(R.id.container, VideoExploreFragment())
				.commit()
		}
	}

	/**
	 * System bars (BaseActivity is edge-to-edge): keep the toolbar below the
	 * status bar. The insets are returned unconsumed so VideoExploreFragment
	 * can pad its own content.
	 */
	override fun onApplyWindowInsets(
		v: View,
		insets: WindowInsetsCompat,
	): WindowInsetsCompat {
		val barsInsets = insets.getInsets(WindowInsetsCompat.Type.systemBars())
		viewBinding.toolbar.updatePadding(top = barsInsets.top)
		return insets
	}
}
