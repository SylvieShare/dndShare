package ru.dndshare.preview

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.widget.FrameLayout
import android.widget.ImageView
import ru.dndshare.data.CoverSize

internal class CoverPhotoView @JvmOverloads constructor(
    context:Context,private val viewport:(CoverSize)->Unit={},
):FrameLayout(context) {
    private fun layer()=ImageView(context).also {
        it.scaleType=ImageView.ScaleType.CENTER_CROP
        addView(it,LayoutParams(LayoutParams.MATCH_PARENT,LayoutParams.MATCH_PARENT))
    }
    private var front=layer()
    private var back=layer()
    private var image:Bitmap?=null
    init {
        setBackgroundColor(Color.BLACK)
        keepScreenOn=true
        contentDescription="Фотография персонажа"
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        if (w>0 && h>0) viewport(CoverSize(w,h))
    }
    fun show(bitmap:Bitmap) {
        if (bitmap===image) return
        val animate=image!=null && ValueAnimator.areAnimatorsEnabled()
        front.animate().cancel()
        back.animate().cancel()
        image=bitmap
        val previous=front
        front=back
        back=previous
        previous.alpha=1f
        front.setImageBitmap(bitmap)
        front.bringToFront()
        front.alpha=if (animate) 0f else 1f
        if (animate) front.animate().alpha(1f).setDuration(450).withEndAction { previous.setImageDrawable(null) }.start()
        else previous.setImageDrawable(null)
    }
    fun clear() {
        image=null
        for (layer in listOf(front,back)) {
            layer.animate().cancel()
            layer.setImageDrawable(null)
        }
    }
}
