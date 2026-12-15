#include <jni.h>
#include "quickjs.h"
#include <stdint.h>
#include <math.h>
#include <string.h>
JNIEXPORT jintArray JNICALL Java_com_ourmusic_player_NativePresetEngine_gains(JNIEnv *env,jclass cls,jint mode){
    (void)cls;
    const char *scripts[]={"[0,0,0,0,0,0,0,0,0,0]","[5,4,3,1,0,0,0,0,0,0]","[0,0,0,1,2,3,3,1,0,0]","[0,0,0,0,0,0,-1,-2,-3,-4]"};
    if(mode<0||mode>=4)return NULL;
    JSRuntime *rt=JS_NewRuntime();if(!rt)return NULL;
    JS_SetMemoryLimit(rt,4*1024*1024);JS_SetMaxStackSize(rt,256*1024);
    JSContext *ctx=JS_NewContext(rt);if(!ctx){JS_FreeRuntime(rt);return NULL;}
    JSValue val=JS_Eval(ctx,scripts[mode],strlen(scripts[mode]),"built-in",JS_EVAL_TYPE_GLOBAL);
    jintArray result=NULL;jint gains[10];
    if(JS_IsException(val))goto done;
    for(uint32_t i=0;i<10;i++){
        JSValue x=JS_GetPropertyUint32(ctx,val,i);int32_t n=0;
        int ok=JS_ToInt32(ctx,&n,x);JS_FreeValue(ctx,x);
        if(ok<0||n<-12||n>6)goto done;
        gains[i]=n;
    }
    result=(*env)->NewIntArray(env,10);if(result)(*env)->SetIntArrayRegion(env,result,0,10,gains);
done:
    JS_FreeValue(ctx,val);JS_FreeContext(ctx);JS_FreeRuntime(rt);return result;
}
