package com.ourmusic.foundation

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.*

/**
 * Adapted from OUR MUSIC V1.9.5 magnetic liquid navigation.
 * Retains its lens geometry, damped spring, velocity stretch, gradient rim,
 * and icon magnetism. The independent content host is sampled live through a GPU lens.
 */
class GlassNavView(context: Context) : LinearLayout(context) {
    var onSelect: (Int) -> Unit = {}
    var backdropHost: View?=null
    private val hostLocation=IntArray(2)
    private val navLocation=IntArray(2)
    private val lensRenderer by lazy { if(android.os.Build.VERSION.SDK_INT>=33) runCatching { LiveGlassRenderer() }.getOrNull() else null }
    private fun drawBackdrop(c:Canvas,shape:Path,zoom:Float) {
        val host=backdropHost ?: return
        if(!c.isHardwareAccelerated||host.width<=0||host.height<=0)return
        host.getLocationInWindow(hostLocation);getLocationInWindow(navLocation)
        val save=c.save()
        try {
            c.clipPath(shape)
            if(zoom!=1f)c.scale(zoom,zoom,lens,height/2f)
            c.translate((hostLocation[0]-navLocation[0]).toFloat(),(hostLocation[1]-navLocation[1]).toFloat())
            host.draw(c)
        } finally { c.restoreToCount(save) }
    }
    private val shellPath=Path()
    private fun drawRefraction(c:Canvas,lift:Float) {
        val host=backdropHost ?: return
        if(!c.isHardwareAccelerated||host.width<=0||host.height<=0)return
        host.getLocationInWindow(hostLocation);getLocationInWindow(navLocation)
        val x=(hostLocation[0]-navLocation[0]).toFloat()
        val y=(hostLocation[1]-navLocation[1]).toFloat()
        val result=if(android.os.Build.VERSION.SDK_INT>=33) runCatching {
            lensRenderer?.draw(c,host,x,y,width,height,gel,bounds,lift,dp(1f)) ?: false
        }.getOrDefault(false) else false
        if(!result)drawBackdrop(c,gel,1.10f+.075f*lift)
    }
    private var selectedTab=0
    private var lens=-1f
    private var downX=0f
    private var lastX=0f
    private var lastAt=0L
    private var velocity=0f
    private var bulge=0f
    private var stretch=0f
    private var tail=0f
    private var dragging=false
    private var hover=0
    private var motion: ValueAnimator?=null
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bounds=RectF()
    private val gel=Path()
    private val labels=listOf("홈","검색","보관함")
    private val glyphs=listOf("⌂","⌕","♫")
    private fun dp(n:Float)=n*resources.displayMetrics.density
    private fun cell()=(width-paddingLeft-paddingRight)/3f
    private fun center(i:Int)=paddingLeft+cell()*(i+.5f)
    private fun index(x:Float)=((x-paddingLeft)/max(1f,cell())).toInt().coerceIn(0,2)
    init {
        orientation=HORIZONTAL
        gravity=Gravity.CENTER
        setWillNotDraw(false)
        clipChildren=false
        clipToPadding=false
        setPadding(dp(4f).toInt(),dp(12f).toInt(),dp(4f).toInt(),dp(12f).toInt())
        labels.forEachIndexed { i,label ->
            val v=TextView(context)
            v.text=glyphs[i]+"\n"+label
            v.textSize=15f
            v.gravity=Gravity.CENTER
            v.contentDescription=label
            v.setTextColor(Color.WHITE)
            v.isFocusable=true
            v.setOnClickListener { activate(i) }
            addView(v,LayoutParams(0,LayoutParams.MATCH_PARENT,1f))
        }
    }
    private fun activate(i:Int) {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        select(i)
        onSelect(i)
    }
    fun select(i:Int) {
        val n=i.coerceIn(0,2)
        if(n==selectedTab && lens>=0 && !dragging)return
        selectedTab=n
        dragging=false
        updateLabels(n)
        settle()
    }
    private fun updateLabels(i:Int) {
        for(j in 0 until childCount) {
            val v=getChildAt(j) as TextView
            v.isSelected=j==i
            v.setTextColor(if(j==i)0xff81baff.toInt() else 0xffa2aab6.toInt())
        }
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int) {
        super.onSizeChanged(w,h,ow,oh)
        motion?.cancel()
        lens=center(selectedTab)
        bulge=0f;stretch=0f;tail=0f
        magnet()
    }
    private fun magnet(){
        val amount=bulge.coerceIn(0f,1.25f)
        for(i in 0 until childCount) {
            val v=getChildAt(i)
            val dx=lens-center(i)
            val distance=abs(dx)/max(1f,cell())
            val influence=exp(-distance*distance*2.7f)*amount
            v.translationX=(dx*.65f*influence).coerceIn(-dp(12f),dp(12f))
            v.translationY=-dp(4f)*influence
            v.scaleX=1f+.17f*influence
            v.scaleY=1f+.22f*influence
        }
        postInvalidateOnAnimation()
    }
    private fun settle(){
        motion?.cancel()
        val end=center(selectedTab)
        if(lens<0||width==0||!ValueAnimator.areAnimatorsEnabled()){
            lens=end;bulge=0f;stretch=0f;tail=0f;magnet();return
        }
        val start=lens;val startBulge=bulge;val startStretch=stretch;val startTail=tail
        val kick=min(1.25f,.5f+abs(end-start)/max(1f,cell())*.26f+abs(velocity)*.04f)
        motion=ValueAnimator.ofFloat(0f,1f).apply {
            duration=340
            interpolator=LinearInterpolator()
            addUpdateListener { animator ->
                val t=animator.animatedValue as Float
                val d=exp(-6.6f*t);val wave=sin(10.5f*t);val cosine=cos(10.5f*t)
                lens=(end+(start-end)*d*(cosine+.35f*wave)).coerceIn(center(0)-dp(5f),center(2)+dp(5f))
                bulge=max(0f,startBulge*d+kick*d*wave);stretch=startStretch*d+kick*d*wave;tail=startTail*d
                if(t>=.999f){lens=end;bulge=0f;stretch=0f;tail=0f;velocity=0f}
                magnet()
            }
            start()
        }
    }
    override fun onDraw(c:Canvas){
        super.onDraw(c)
        if(lens<0||cell()<=0)return
        val h=height.toFloat()
        val rim=RectF(dp(1f),dp(10f),width-dp(1f),h-dp(10f))
        shellPath.reset();shellPath.addRoundRect(rim,dp(28f),dp(28f),Path.Direction.CW)
        drawBackdrop(c,shellPath,1f)
        pen.style=Paint.Style.FILL
        pen.shader=LinearGradient(0f,rim.top,width.toFloat(),rim.bottom,intArrayOf(0x841d293a.toInt(),0x8012161e.toInt(),0x84212d40.toInt()),null,Shader.TileMode.CLAMP)
        c.drawRoundRect(rim,dp(28f),dp(28f),pen)
        pen.shader=null;pen.style=Paint.Style.STROKE;pen.strokeWidth=dp(1f);pen.color=0x43ffffff
        c.drawRoundRect(rim,dp(28f),dp(28f),pen)
        val lift=max(0f,bulge)
        val half=cell()*.5f-dp(4f)+dp(13f)*lift+dp(6f)*max(0f,stretch)
        var l=lens-half-dp(7f)*max(0f,tail);var r=lens+half+dp(7f)*max(0f,-tail)
        val top=dp(15f)-dp(12f)*lift;val bottom=h-dp(15f)+dp(8f)*lift
        if(lift<.02f){l=max(dp(2f),l);r=min(width-dp(2f),r)}
        bounds.set(l,top,r,bottom);val round=min(bounds.width()/2,bounds.height()/2)
        gel.reset();gel.addRoundRect(bounds,round,round,Path.Direction.CW)
        pen.style=Paint.Style.FILL;pen.shader=null;pen.color=0x26000000
        c.save();c.translate(0f,dp(3f));c.drawPath(gel,pen);c.restore()
        drawRefraction(c,lift)
        pen.shader=LinearGradient(l,top,r,bottom,intArrayOf(0x70ffffff,0x17ffffff,0x12ffffff,0x53ffffff),floatArrayOf(0f,.29f,.69f,1f),Shader.TileMode.CLAMP)
        c.drawPath(gel,pen)
        val saved=c.save();c.clipPath(gel)
        pen.shader=RadialGradient(l+round*.6f,top+dp(1f),max(dp(20f),bounds.width()*.64f),intArrayOf(0x65ffffff,0x1bffffff,0x00ffffff),floatArrayOf(0f,.25f,1f),Shader.TileMode.CLAMP)
        c.drawRect(bounds,pen);c.restoreToCount(saved)
        pen.style=Paint.Style.STROKE;pen.strokeWidth=max(1f,dp(1f))
        pen.shader=LinearGradient(l,top,r,bottom,intArrayOf(0xd0ffffff.toInt(),0x58ffffff,0x22ffffff,0xa0ffffff.toInt()),floatArrayOf(0f,.25f,.68f,1f),Shader.TileMode.CLAMP)
        c.drawPath(gel,pen);pen.shader=null;pen.style=Paint.Style.FILL
        if(isShown&&windowVisibility==View.VISIBLE){
            if(dragging||motion?.isRunning==true)postInvalidateOnAnimation()
            else postInvalidateDelayed(33)
        }
    }
    private fun begin(e:MotionEvent){
        downX=e.x;lastX=e.x;lastAt=e.eventTime;velocity=0f;hover=selectedTab;dragging=false
    }
    override fun onInterceptTouchEvent(e:MotionEvent):Boolean{
        if(e.actionMasked==MotionEvent.ACTION_DOWN)begin(e)
        if(e.actionMasked==MotionEvent.ACTION_MOVE&&abs(e.x-downX)>dp(2f)){parent.requestDisallowInterceptTouchEvent(true);moveLens(e);return true}
        return false
    }
    private fun moveLens(e:MotionEvent){
        dragging=true;motion?.cancel();parent.requestDisallowInterceptTouchEvent(true)
        val delta=e.x-lastX;val elapsed=max(8L,e.eventTime-lastAt)
        velocity=.55f*velocity+.45f*(delta/max(1f,dp(1f))*16f/elapsed)
        val enabled=ValueAnimator.areAnimatorsEnabled()
        bulge=if(enabled)min(1.24f,.95f+abs(velocity)*.028f) else 0f
        stretch=if(enabled)min(1.2f,.36f+abs(velocity)*.065f) else 0f
        tail=if(enabled)(velocity*.08f).coerceIn(-1.2f,1.2f) else 0f
        lastX=e.x;lastAt=e.eventTime;lens=e.x.coerceIn(center(0),center(2))
        val n=index(e.x)
        if(n!=hover){hover=n;updateLabels(n);performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)}
        magnet()
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->{begin(e);return true}
            MotionEvent.ACTION_MOVE->{moveLens(e);return true}
            MotionEvent.ACTION_UP->{selectedTab=index(e.x);dragging=false;parent.requestDisallowInterceptTouchEvent(false);updateLabels(selectedTab);settle();onSelect(selectedTab);performClick();return true}
            MotionEvent.ACTION_CANCEL->{dragging=false;parent.requestDisallowInterceptTouchEvent(false);updateLabels(selectedTab);settle();return true}
        }
        return true
    }
    override fun performClick():Boolean{super.performClick();return true}
    override fun onDetachedFromWindow(){motion?.cancel();super.onDetachedFromWindow()}
}
