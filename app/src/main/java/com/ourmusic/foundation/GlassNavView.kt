package com.ourmusic.foundation

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.Choreographer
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
    // Separate node so the shell and moving lens never overwrite each other's display list.
    private val shellRenderer by lazy { if(android.os.Build.VERSION.SDK_INT>=33) runCatching { LiveGlassRenderer() }.getOrNull() else null }
    private fun drawFrostedShell(c:Canvas,rim:RectF) {
        val host=backdropHost ?: return
        if(!c.isHardwareAccelerated||host.width<=0||host.height<=0)return
        host.getLocationInWindow(hostLocation);getLocationInWindow(navLocation)
        val x=(hostLocation[0]-navLocation[0]).toFloat()
        val y=(hostLocation[1]-navLocation[1]).toFloat()
        val done=if(android.os.Build.VERSION.SDK_INT>=33) runCatching {
            shellRenderer?.draw(c,host,x,y,width,height,shellPath,rim,0f,dp(1f),refract=false) ?: false
        }.getOrDefault(false) else false
        if(!done)drawBackdrop(c,shellPath,1f)
    }
    private fun drawRefraction(c:Canvas,lift:Float,clarity:Float) {
        val host=backdropHost ?: return
        if(!c.isHardwareAccelerated||host.width<=0||host.height<=0)return
        host.getLocationInWindow(hostLocation);getLocationInWindow(navLocation)
        val x=(hostLocation[0]-navLocation[0]).toFloat()
        val y=(hostLocation[1]-navLocation[1]).toFloat()
        val result=if(android.os.Build.VERSION.SDK_INT>=33) runCatching {
            lensRenderer?.draw(c,host,x,y,width,height,gel,bounds,lift,dp(1f),clarity=clarity,wave=liquidWave) ?: false
        }.getOrDefault(false) else false
        if(!result)drawBackdrop(c,gel,GlassLensPhysics.fallbackZoom(lift,clarity))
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
    private var fingerDown=false
    private var clarity=0f
    private var liquidWave=0f
    // Fast center follows the finger; softer independent springs carry the gel surface.
    private var targetX=0f
    private val centerSpring=GlassSpring()
    private val liftSpring=GlassSpring()
    private val stretchSpring=GlassSpring()
    private val tailSpring=GlassSpring()
    private val waveSpring=GlassSpring()
    private var framePending=false
    private var lastFrameNanos=0L
    private val dragFrame=Choreographer.FrameCallback { nanos -> advanceDrag(nanos) }
    private var hover=0
    private var motion: ValueAnimator?=null
    private val pen=Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bounds=RectF()
    private val gel=Path()
    private val labels=listOf("홈","둘러보기","라디오","보관함","검색")
    private val glyphs=listOf("home","grid","radio","library","search")
    private fun dp(n:Float)=n*resources.displayMetrics.density
    private fun cell()=(width-paddingLeft-paddingRight)/5f
    private fun center(i:Int)=paddingLeft+cell()*(i+.5f)
    private fun index(x:Float)=((x-paddingLeft)/max(1f,cell())).toInt().coerceIn(0,4)
    init {
        orientation=HORIZONTAL
        gravity=Gravity.CENTER
        setWillNotDraw(false)
        clipChildren=false
        clipToPadding=false
        setPadding(dp(4f).toInt(),dp(9f).toInt(),dp(4f).toInt(),dp(9f).toInt())
        labels.forEachIndexed { i,label ->
            val v=TextView(context)
            v.text=label
            v.textSize=10.5f
            v.setCompoundDrawables(null,GlassIcon(context,glyphs[i],if(i==0)Color.WHITE else 0xffb9b9bd.toInt(),22f),null,null)
            v.compoundDrawablePadding=dp(3f).toInt()
            v.gravity=Gravity.CENTER
            v.contentDescription=label
            v.setTextColor(if(i==0)Color.WHITE else 0xffb9b9bd.toInt())
            v.isFocusable=true
            v.setOnClickListener { activate(i) }
            addView(v,LayoutParams(0,LayoutParams.MATCH_PARENT,1f))
        }
    }
    private fun activate(i:Int) {
        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        finishGesture(i)
    }
    private fun finishGesture(selection:Int?=null) {
        if(selection!=null)selectedTab=selection.coerceIn(0,4)
        fingerDown=false
        dragging=false
        stopDragFrames()
        parent?.requestDisallowInterceptTouchEvent(false)
        updateLabels(selectedTab)
        settle()
        if(selection!=null)onSelect(selectedTab)
    }
    fun select(i:Int) {
        val n=i.coerceIn(0,4)
        if(n==selectedTab && lens>=0)return
        selectedTab=n
        fingerDown=false
        dragging=false
        stopDragFrames()
        updateLabels(n)
        settle()
    }
    private fun updateLabels(i:Int) {
        for(j in 0 until childCount) {
            val v=getChildAt(j) as TextView
            v.isSelected=j==i
            val color=if(j==i)Color.WHITE else 0xffb9b9bd.toInt()
            v.setTextColor(color)
            v.setCompoundDrawables(null,GlassIcon(context,glyphs[j],color,22f),null,null)
        }
    }
    override fun onSizeChanged(w:Int,h:Int,ow:Int,oh:Int) {
        super.onSizeChanged(w,h,ow,oh)
        motion?.cancel()
        stopDragFrames()
        lens=center(selectedTab);targetX=lens
        bulge=0f;stretch=0f;tail=0f;clarity=0f;liquidWave=0f
        centerSpring.snap(lens);liftSpring.snap(0f);stretchSpring.snap(0f);tailSpring.snap(0f);waveSpring.snap(0f)
        fingerDown=false;dragging=false
        updateLabels(selectedTab)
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
    private fun stopDragFrames(){
        if(framePending)Choreographer.getInstance().removeFrameCallback(dragFrame)
        framePending=false;lastFrameNanos=0L
    }
    private fun requestDragFrame(){
        if(!framePending&&fingerDown&&ValueAnimator.areAnimatorsEnabled()&&isAttachedToWindow){
            framePending=true
            Choreographer.getInstance().postFrameCallback(dragFrame)
        }
    }
    private fun advanceDrag(nanos:Long){
        framePending=false
        if(!fingerDown||!isAttachedToWindow||!ValueAnimator.areAnimatorsEnabled()){
            lastFrameNanos=0L
            if(fingerDown){lens=targetX;bulge=0f;stretch=0f;tail=0f;liquidWave=0f;magnet()}
            return
        }
        val dt=if(lastFrameNanos==0L)1f/120f else ((nanos-lastFrameNanos)/1e9f).coerceIn(0f,.05f)
        lastFrameNanos=nanos
        val idle=(SystemClock.uptimeMillis()-lastAt-16L).coerceAtLeast(0L)
        val wind=velocity*exp(-idle.toFloat()/65f)
        // Center responds very quickly while the trailing surface takes longer to settle.
        centerSpring.step(targetX,dt,58f,.86f)
        lens=centerSpring.value.coerceIn(center(0),center(4))
        val lag=((targetX-lens)/max(1f,dp(22f))).coerceIn(-1.2f,1.2f)
        liftSpring.step(min(1.24f,.95f+abs(wind)*.028f),dt,30f,.78f)
        stretchSpring.step(min(1.2f,.32f+abs(wind)*.065f),dt,23f,.66f)
        tailSpring.step((wind*.09f+lag*.35f).coerceIn(-1.2f,1.2f),dt,18f,.60f)
        waveSpring.step((wind*.115f+lag*.38f).coerceIn(-1.2f,1.2f),dt,15f,.48f)
        bulge=liftSpring.value.coerceIn(0f,1.24f)
        stretch=stretchSpring.value.coerceIn(0f,1.2f)
        tail=tailSpring.value.coerceIn(-1.2f,1.2f)
        liquidWave=waveSpring.value.coerceIn(-1.2f,1.2f)
        magnet()
        requestDragFrame()
    }
    private fun settle(){
        stopDragFrames()
        motion?.cancel()
        val end=center(selectedTab)
        if(lens<0||width==0||!ValueAnimator.areAnimatorsEnabled()){
            lens=end;bulge=0f;stretch=0f;tail=0f;clarity=0f;liquidWave=0f;velocity=0f;magnet();return
        }
        val start=lens;val startBulge=bulge;val startStretch=stretch;val startTail=tail;val startClarity=clarity;val startWave=liquidWave
        val kick=min(1.25f,.5f+abs(end-start)/max(1f,cell())*.26f+abs(velocity)*.04f)
        val direction=if(abs(velocity)>.10f)sign(velocity) else if(abs(end-start)>1f)sign(end-start) else 1f
        motion=ValueAnimator.ofFloat(0f,1f).apply {
            duration=480
            interpolator=LinearInterpolator()
            addUpdateListener { animator ->
                val t=animator.animatedValue as Float
                // Preserve the original fast, bouncy return; follow it with a longer, softer surface wave.
                val d=exp(-8.4f*t);val wave=sin(14.8f*t);val cosine=cos(14.8f*t)
                lens=(end+(start-end)*d*(cosine+.35f*wave)).coerceIn(center(0)-dp(5f),center(4)+dp(5f))
                bulge=max(0f,startBulge*d+kick*d*wave);stretch=startStretch*d+kick*d*wave
                val slosh=GlassLensPhysics.releaseRipple(startWave,kick*direction,t)
                liquidWave=slosh
                tail=(startTail*d+.34f*slosh).coerceIn(-1.2f,1.2f)
                clarity=GlassLensPhysics.releaseClarity(startClarity,(t*480f/340f).coerceAtMost(1f))
                if(t>=.999f){lens=end;bulge=0f;stretch=0f;tail=0f;clarity=0f;liquidWave=0f;velocity=0f}
                magnet()
            }
            start()
        }
    }
    /** Two-flow cubic capsule: the leading and trailing shoulders deform
     * independently while tangent-continuous curves keep the rim soft. */
    private fun buildGel(l:Float,top:Float,r:Float,bottom:Float,round:Float){
        gel.reset()
        val xl=l+round;val xr=r-round;val span=xr-xl
        if(span<dp(3f)||abs(liquidWave)+abs(tail)<.025f){
            gel.addRoundRect(bounds,round,round,Path.Direction.CW)
            return
        }
        val wave=dp(4.0f)*liquidWave
        val slope=dp(2.6f)*tail+wave*.42f
        val tl=top-slope;val tr=top+slope
        val bl=bottom+slope*.55f;val br=bottom-slope*.55f
        val cy=(top+bottom)/2f
        val yl=cy+wave*.35f;val yr=cy-wave*.35f
        val mid=(xl+xr)*.5f
        val peak=top-wave*.68f
        val trough=bottom+wave*.42f
        val k=.5522848f
        gel.moveTo(xl,tl)
        gel.cubicTo(xl+span*.17f,tl,mid-span*.17f,peak,mid,peak)
        gel.cubicTo(mid+span*.17f,peak,xr-span*.17f,tr,xr,tr)
        gel.cubicTo(xr+round*k,tr,r,yr-(yr-tr)*k,r,yr)
        gel.cubicTo(r,yr+(br-yr)*k,xr+round*k,br,xr,br)
        gel.cubicTo(xr-span*.17f,br,mid+span*.17f,trough,mid,trough)
        gel.cubicTo(mid-span*.17f,trough,xl+span*.17f,bl,xl,bl)
        gel.cubicTo(xl-round*k,bl,l,yl+(bl-yl)*k,l,yl)
        gel.cubicTo(l,yl-(yl-tl)*k,xl-round*k,tl,xl,tl)
        gel.close()
        gel.computeBounds(bounds,true)
    }
    override fun onDraw(c:Canvas){
        super.onDraw(c)
        if(lens<0||cell()<=0)return
        val h=height.toFloat()
        val rim=RectF(dp(1f),dp(2f),width-dp(1f),h-dp(2f))
        shellPath.reset();shellPath.addRoundRect(rim,rim.height()/2f,rim.height()/2f,Path.Direction.CW)
        drawFrostedShell(c,rim)
        pen.style=Paint.Style.FILL
        pen.shader=LinearGradient(0f,rim.top,width.toFloat(),rim.bottom,intArrayOf(0x80606a79.toInt(),0x602d3542,0x80454f60.toInt()),null,Shader.TileMode.CLAMP)
        c.drawRoundRect(rim,rim.height()/2f,rim.height()/2f,pen)
        pen.shader=null;pen.style=Paint.Style.STROKE;pen.strokeWidth=dp(1f);pen.color=0xa0ffffff.toInt()
        c.drawRoundRect(rim,rim.height()/2f,rim.height()/2f,pen)
        val lift=max(0f,bulge)
        val half=cell()*.5f-dp(4f)+dp(13f)*lift+dp(6f)*max(0f,stretch)
        var l=lens-half-dp(7f)*max(0f,tail);var r=lens+half+dp(7f)*max(0f,-tail)
        val top=dp(5f)-dp(15f)*lift;val bottom=h-dp(5f)+dp(5f)*lift
        if(lift<.02f){l=max(dp(2f),l);r=min(width-dp(2f),r)}
        bounds.set(l,top,r,bottom);val round=min(bounds.width()/2,bounds.height()/2)
        buildGel(l,top,r,bottom,round)
        pen.style=Paint.Style.FILL;pen.shader=null;pen.color=0x26000000
        c.save();c.translate(0f,dp(3f));c.drawPath(gel,pen);c.restore()
        drawRefraction(c,lift,clarity)
        // Fade the white veil and glare as the pressed lens becomes optically clear.
        fun white(rest:Int,pressed:Int)=((GlassLensPhysics.blend(rest.toFloat(),pressed.toFloat(),clarity).roundToInt().coerceIn(0,255)) shl 24) or 0x00ffffff
        pen.shader=LinearGradient(l,top,r,bottom,intArrayOf(white(72,19),white(34,5),white(28,3),white(64,15)),floatArrayOf(0f,.29f,.69f,1f),Shader.TileMode.CLAMP)
        c.drawPath(gel,pen)
        val saved=c.save();c.clipPath(gel)
        pen.shader=RadialGradient(l+round*.6f,top+dp(1f),max(dp(20f),bounds.width()*.64f),intArrayOf(white(101,46),white(27,6),0x00ffffff),floatArrayOf(0f,.25f,1f),Shader.TileMode.CLAMP)
        c.drawRect(bounds,pen);c.restoreToCount(saved)
        pen.style=Paint.Style.STROKE;pen.strokeWidth=max(1f,dp(1f))
        pen.shader=LinearGradient(l,top,r,bottom,intArrayOf(0x85ffffff.toInt(),0x28ffffff,0x10ffffff,0x65ffffff),floatArrayOf(0f,.25f,.68f,1f),Shader.TileMode.CLAMP)
        c.drawPath(gel,pen);pen.shader=null;pen.style=Paint.Style.FILL
        if(isShown&&windowVisibility==View.VISIBLE){
            if(fingerDown||dragging||motion?.isRunning==true)postInvalidateOnAnimation()
            else postInvalidateDelayed(33)
        }
    }
    private fun begin(e:MotionEvent){
        motion?.cancel()
        stopDragFrames()
        downX=e.x;lastX=e.x;lastAt=e.eventTime;velocity=0f
        hover=index(e.x);dragging=false;fingerDown=true;clarity=1f
        val enabled=ValueAnimator.areAnimatorsEnabled()
        bulge=if(enabled).95f else 0f
        stretch=if(enabled).32f else 0f
        tail=0f;liquidWave=0f
        lens=e.x.coerceIn(center(0),center(4));targetX=lens
        centerSpring.snap(lens);liftSpring.snap(bulge);stretchSpring.snap(stretch);tailSpring.snap(0f);waveSpring.snap(0f)
        updateLabels(hover)
        magnet()
        requestDragFrame()
    }
    // Observe the entire touch lifecycle, including taps consumed by child TextViews.
    override fun dispatchTouchEvent(e:MotionEvent):Boolean {
        if(e.actionMasked==MotionEvent.ACTION_DOWN)begin(e)
        val handled=super.dispatchTouchEvent(e)
        if(fingerDown&&(e.actionMasked==MotionEvent.ACTION_UP||e.actionMasked==MotionEvent.ACTION_CANCEL||!handled&&e.actionMasked==MotionEvent.ACTION_DOWN)){
            finishGesture()
        }
        return handled
    }
    override fun onInterceptTouchEvent(e:MotionEvent):Boolean{
        if(e.actionMasked==MotionEvent.ACTION_MOVE&&abs(e.x-downX)>dp(2f)){
            parent?.requestDisallowInterceptTouchEvent(true)
            moveLens(e)
            return true
        }
        return false
    }
    private fun moveLens(e:MotionEvent){
        dragging=true;fingerDown=true;clarity=1f;motion?.cancel()
        parent?.requestDisallowInterceptTouchEvent(true)
        val delta=e.x-lastX;val elapsed=max(8L,e.eventTime-lastAt)
        velocity=.55f*velocity+.45f*(delta/max(1f,dp(1f))*16f/elapsed)
        lastX=e.x;lastAt=e.eventTime;targetX=e.x.coerceIn(center(0),center(4))
        val n=index(e.x)
        if(n!=hover){hover=n;updateLabels(n);GlassSwipeHaptics.tick(this)}
        if(ValueAnimator.areAnimatorsEnabled())requestDragFrame()
        else{lens=targetX;bulge=0f;stretch=0f;tail=0f;liquidWave=0f;magnet()}
    }
    override fun onTouchEvent(e:MotionEvent):Boolean{
        when(e.actionMasked){
            MotionEvent.ACTION_DOWN->return true
            MotionEvent.ACTION_MOVE->{moveLens(e);return true}
            MotionEvent.ACTION_UP->{finishGesture(index(e.x));performClick();return true}
            MotionEvent.ACTION_CANCEL->{finishGesture();return true}
        }
        return true
    }
    override fun performClick():Boolean{super.performClick();return true}
    override fun onDetachedFromWindow(){motion?.cancel();stopDragFrames();fingerDown=false;dragging=false;clarity=0f;liquidWave=0f;super.onDetachedFromWindow()}
}

/** Small monochrome vector glyphs, drawn at device density. */
internal class GlassIcon(context:Context,private val kind:String,private val tint:Int,size:Float=22f):android.graphics.drawable.Drawable(){
    private val p=Paint(Paint.ANTI_ALIAS_FLAG)
    private val intrinsic=(size*context.resources.displayMetrics.density+.5f).toInt()
    init{setBounds(0,0,intrinsic,intrinsic)}
    override fun getIntrinsicWidth()=intrinsic
    override fun getIntrinsicHeight()=intrinsic
    override fun draw(c:Canvas){
        val saved=c.save();c.translate(bounds.left.toFloat(),bounds.top.toFloat());c.scale(bounds.width()/24f,bounds.height()/24f)
        p.color=tint;p.strokeWidth=1.65f;p.strokeCap=Paint.Cap.ROUND;p.strokeJoin=Paint.Join.ROUND;p.style=Paint.Style.STROKE
        fun line(x:Float,y:Float,a:Float,b:Float)=c.drawLine(x,y,a,b,p)
        fun poly(vararg pts:Float){val q=Path();q.moveTo(pts[0],pts[1]);for(i in 2 until pts.size step 2)q.lineTo(pts[i],pts[i+1]);q.close();c.drawPath(q,p)}
        when(kind){
            "home"->{p.style=Paint.Style.FILL;poly(2f,11f,12f,2f,22f,11f,19f,11f,19f,21f,14f,21f,14f,14f,10f,14f,10f,21f,5f,21f,5f,11f)}
            "grid"->{for(x in listOf(3f,13f))for(y in listOf(3f,13f))c.drawRoundRect(x,y,x+8f,y+8f,1.6f,1.6f,p)}
            "radio"->{c.drawRoundRect(2.5f,7f,21.5f,21f,2.4f,2.4f,p);line(5f,7f,19f,2f);c.drawCircle(8f,14f,3f,p);line(14f,12f,18f,12f);line(14f,16f,18f,16f)}
            "library"->{line(6f,3f,18f,3f);line(4f,6f,20f,6f);c.drawRoundRect(3f,9f,21f,21f,2f,2f,p)}
            "search"->{c.drawCircle(10f,10f,7f,p);line(15f,15f,21f,21f)}
            "play"->{p.style=Paint.Style.FILL;poly(6f,2f,22f,12f,6f,22f)}
            "pause"->{p.style=Paint.Style.FILL;c.drawRoundRect(5f,3f,10f,21f,1f,1f,p);c.drawRoundRect(14f,3f,19f,21f,1f,1f,p)}
            "previous"->{p.style=Paint.Style.FILL;c.drawRect(3f,4f,5.5f,20f,p);poly(14f,4f,6f,12f,14f,20f);poly(22f,4f,14f,12f,22f,20f)}
            "next"->{p.style=Paint.Style.FILL;c.drawRect(18.5f,4f,21f,20f,p);poly(2f,4f,10f,12f,2f,20f);poly(10f,4f,18f,12f,10f,20f)}
            else->{line(9f,5f,19f,3f);line(19f,3f,19f,16f);line(9f,5f,9f,19f);c.drawOval(3f,16f,9f,21f,p);c.drawOval(13f,13f,19f,18f,p)}
        }
        c.restoreToCount(saved)
    }
    override fun setAlpha(alpha:Int){p.alpha=alpha}
    override fun setColorFilter(filter:ColorFilter?){p.colorFilter=filter}
    @Deprecated("Deprecated in Java") override fun getOpacity()=PixelFormat.TRANSLUCENT
}
