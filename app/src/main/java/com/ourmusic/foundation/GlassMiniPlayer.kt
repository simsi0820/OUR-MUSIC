package com.ourmusic.foundation

import android.content.Context
import android.graphics.*
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ImageView
import android.text.TextUtils

/** A separate live glass capsule, matching the old OUR MUSIC compact player. */
class GlassMiniPlayer(context:Context):LinearLayout(context){
    var backdropHost:View?=null
    var onOpen:()->Unit={}
    var onPrevious:()->Unit={}
    var onPlay:()->Unit={}
    var onNext:()->Unit={}
    private val title=TextView(context)
    private val artist=TextView(context)
    private val art=ImageView(context)
    private val play=ImageView(context)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val shape=Path()
    private val rect=RectF()
    private val loc=IntArray(2)
    private val hostLoc=IntArray(2)
    private val renderer by lazy{if(android.os.Build.VERSION.SDK_INT>=33)runCatching{LiveGlassRenderer()}.getOrNull() else null}
    private fun dp(v:Float)=v*resources.displayMetrics.density
    private fun px(v:Float)=dp(v).toInt()
    init{
        orientation=HORIZONTAL
        gravity=Gravity.CENTER_VERTICAL
        setWillNotDraw(false)
        setPadding(px(10f),px(5f),px(10f),px(5f))
        art.setImageDrawable(GlassIcon(context,"music",0xffc7c7cc.toInt(),20f))
        art.scaleType=ImageView.ScaleType.CENTER_INSIDE
        art.background=android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,intArrayOf(0x66777780,0x22333338)).apply{cornerRadius=dp(10f);setStroke(px(1f).coerceAtLeast(1),0x88ffffff.toInt())}
        art.contentDescription="앨범 커버";art.setOnClickListener{onOpen()}
        addView(art,LayoutParams(px(42f),px(42f)).apply{marginEnd=px(10f)})
        val info=LinearLayout(context).apply{orientation=VERTICAL;gravity=Gravity.CENTER_VERTICAL;setOnClickListener{onOpen()}}
        title.textSize=14.5f;title.setTextColor(Color.WHITE);title.setTypeface(null,android.graphics.Typeface.BOLD);title.isSingleLine=true;title.ellipsize=TextUtils.TruncateAt.END
        artist.textSize=12f;artist.setTextColor(0xffb7b7bc.toInt());artist.isSingleLine=true;artist.ellipsize=TextUtils.TruncateAt.END
        info.addView(title);info.addView(artist);addView(info,LayoutParams(0,LayoutParams.MATCH_PARENT,1f))
        fun control(view:ImageView,kind:String,description:String,action:()->Unit){
            view.setImageDrawable(GlassIcon(context,kind,Color.WHITE,22f))
            view.scaleType=ImageView.ScaleType.CENTER_INSIDE;view.contentDescription=description
            view.setOnClickListener{action()};view.isFocusable=true
            addView(view,LayoutParams(px(39f),LayoutParams.MATCH_PARENT))
        }
        control(ImageView(context),"previous","이전 곡"){onPrevious()}
        control(play,"play","재생"){onPlay()}
        control(ImageView(context),"next","다음 곡"){onNext()}
        bind("재생할 음악 선택","OUR MUSIC",false)
    }
    fun bind(name:String,by:String,playing:Boolean){
        if(title.text.toString()!=name)title.text=name
        if(artist.text.toString()!=by)artist.text=by
        val kind=if(playing)"pause" else "play"
        if(play.tag!=kind){play.tag=kind;play.setImageDrawable(GlassIcon(context,kind,Color.WHITE,24f));play.contentDescription=if(playing)"일시정지" else "재생"}
    }
    fun setArtwork(bitmap:Bitmap?){
        if(bitmap!=null){art.setImageBitmap(bitmap);art.scaleType=ImageView.ScaleType.CENTER_CROP;art.clipToOutline=true}
        else{art.setImageDrawable(GlassIcon(context,"music",0xffc7c7cc.toInt(),20f));art.scaleType=ImageView.ScaleType.CENTER_INSIDE}
    }
    override fun onDraw(c:Canvas){
        super.onDraw(c)
        if(width<=0||height<=0)return
        rect.set(dp(1f),dp(1f),width-dp(1f),height-dp(1f))
        val radius=rect.height()/2f
        shape.reset();shape.addRoundRect(rect,radius,radius,Path.Direction.CW)
        val host=backdropHost
        if(host!=null&&host.width>0&&c.isHardwareAccelerated){
            host.getLocationInWindow(hostLoc);getLocationInWindow(loc)
            val x=(hostLoc[0]-loc[0]).toFloat();val y=(hostLoc[1]-loc[1]).toFloat()
            val done=if(android.os.Build.VERSION.SDK_INT>=33)runCatching{renderer?.draw(c,host,x,y,width,height,shape,rect,0f,dp(1f))?:false}.getOrDefault(false) else false
            if(!done){val save=c.save();try{c.clipPath(shape);c.translate(x,y);host.draw(c)}finally{c.restoreToCount(save)}}
        }
        paint.style=Paint.Style.FILL
        paint.shader=LinearGradient(0f,rect.top,0f,rect.bottom,intArrayOf(0x903b3b41.toInt(),0x70202024,0x90292930.toInt()),floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
        c.drawPath(shape,paint)
        paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(.85f).coerceAtLeast(1f)
        paint.shader=LinearGradient(0f,rect.top,width.toFloat(),rect.bottom,intArrayOf(0xe0ffffff.toInt(),0x65ffffff,0xb0ffffff.toInt()),null,Shader.TileMode.CLAMP)
        c.drawPath(shape,paint);paint.shader=null;paint.style=Paint.Style.FILL
        if(isShown&&windowVisibility==View.VISIBLE)postInvalidateDelayed(33)
    }
}
