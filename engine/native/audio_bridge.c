#include <jni.h>
#include <stdio.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <time.h>
#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libavutil/channel_layout.h>
#include <libavutil/error.h>
#include <libavutil/mem.h>
#include <libavutil/avutil.h>
#include <libswresample/swresample.h>

#define OUTPUT_LIMIT (1024LL*1024*1024)
typedef struct {
    FILE *out; SwrContext *swr; AVChannelLayout layout;
    int channels, rate, input_rate, fmt; int64_t bytes, deadline;
} Decode;
static int64_t now_sec(void){struct timespec t;clock_gettime(CLOCK_MONOTONIC,&t);return t.tv_sec;}
static int stop(void *opaque){return now_sec()>((Decode*)opaque)->deadline;}
static void le(FILE *f,uint32_t x,int n){for(int i=0;i<n;i++){fputc(x&255,f);x>>=8;}}
static int header(Decode *d){
    if(fseek(d->out,0,SEEK_SET))return AVERROR(EIO);
    fwrite("RIFF",1,4,d->out);le(d->out,36+(uint32_t)d->bytes+(d->bytes&1),4);
    fwrite("WAVEfmt ",1,8,d->out);le(d->out,16,4);le(d->out,1,2);
    le(d->out,d->channels,2);le(d->out,d->rate,4);le(d->out,d->rate*d->channels*3,4);
    le(d->out,d->channels*3,2);le(d->out,24,2);
    fwrite("data",1,4,d->out);le(d->out,(uint32_t)d->bytes,4);
    return ferror(d->out)?AVERROR(EIO):0;
}
static int emit(Decode *d,const AVFrame *f){
    if(stop(d))return AVERROR(ETIMEDOUT);
    if(f && !d->swr){
        d->channels=f->ch_layout.nb_channels;
        d->input_rate=f->sample_rate;d->fmt=f->format;
        if(d->channels<1||d->channels>2||d->input_rate<8000||d->input_rate>768000)return AVERROR(EINVAL);
        d->rate=d->input_rate>192000?(d->input_rate%44100==0?176400:192000):d->input_rate;
        if(av_channel_layout_copy(&d->layout,&f->ch_layout)<0)return AVERROR(ENOMEM);
        int e=swr_alloc_set_opts2(&d->swr,&d->layout,AV_SAMPLE_FMT_S32,d->rate,
            &d->layout,(enum AVSampleFormat)d->fmt,d->input_rate,0,NULL);
        if(e<0)return e;
        if((e=swr_init(d->swr))<0)return e;
        if((e=header(d))<0)return e;
    }
    if(!d->swr)return 0;
    if(f&&(f->sample_rate!=d->input_rate||f->format!=d->fmt||av_channel_layout_compare(&d->layout,&f->ch_layout)!=0))return AVERROR(EINVAL);
    int cap=swr_get_out_samples(d->swr,f?f->nb_samples:0);
    if(cap<0||cap>1048576)return AVERROR(EINVAL);
    if(cap==0)return 0;
    int32_t *samples=av_malloc_array((size_t)cap*d->channels,sizeof(*samples));
    if(!samples)return AVERROR(ENOMEM);
    uint8_t *out=(uint8_t*)samples;
    int n=swr_convert(d->swr,&out,cap,f?(const uint8_t**)f->extended_data:NULL,f?f->nb_samples:0);
    if(n>=0){
        int64_t bytes=(int64_t)n*d->channels*3;
        if(bytes>OUTPUT_LIMIT-d->bytes)n=AVERROR(EFBIG);
        else{
            for(int i=0;i<n*d->channels;i++){
                uint32_t v=(uint32_t)samples[i]>>8;
                le(d->out,v,3);
            }
            d->bytes+=bytes;
            if(ferror(d->out))n=AVERROR(EIO);
        }
    }
    av_free(samples);return n;
}
static int drain(Decode *d,AVCodecContext *codec,AVFrame *frame){
    int r;
    while((r=avcodec_receive_frame(codec,frame))>=0){
        int e=emit(d,frame);av_frame_unref(frame);if(e<0)return e;
    }
    return r==AVERROR(EAGAIN)||r==AVERROR_EOF?0:r;
}
static int convert(const char *src,const char *dst){
    int ret=AVERROR(EINVAL),stream=-1;
    Decode d={0};d.deadline=now_sec()+600;
    AVFormatContext *ic=avformat_alloc_context();
    AVCodecContext *cc=NULL;AVPacket *pkt=av_packet_alloc();AVFrame *frame=av_frame_alloc();
    AVDictionary *opts=NULL;const AVCodec *decoder=NULL;
    if(!ic||!pkt||!frame){ret=AVERROR(ENOMEM);goto done;}
    ic->interrupt_callback.callback=stop;ic->interrupt_callback.opaque=&d;
    ic->probesize=8*1024*1024;ic->max_analyze_duration=5*AV_TIME_BASE;
    av_dict_set(&opts,"protocol_whitelist","file",0);
    if((ret=avformat_open_input(&ic,src,NULL,&opts))<0)goto done;
    if((ret=avformat_find_stream_info(ic,NULL))<0)goto done;
    stream=av_find_best_stream(ic,AVMEDIA_TYPE_AUDIO,-1,-1,&decoder,0);
    if(stream<0){ret=stream;goto done;}
    cc=avcodec_alloc_context3(decoder);if(!cc){ret=AVERROR(ENOMEM);goto done;}
    if((ret=avcodec_parameters_to_context(cc,ic->streams[stream]->codecpar))<0)goto done;
    cc->thread_count=2;
    if((ret=avcodec_open2(cc,decoder,NULL))<0)goto done;
    d.out=fopen(dst,"wb+");if(!d.out){ret=AVERROR(errno);goto done;}
    while((ret=av_read_frame(ic,pkt))>=0){
        if(stop(&d)){ret=AVERROR(ETIMEDOUT);goto done;}
        if(pkt->stream_index==stream){
            ret=avcodec_send_packet(cc,pkt);if(ret<0)goto done;
            if((ret=drain(&d,cc,frame))<0)goto done;
        }
        av_packet_unref(pkt);
    }
    if(ret!=AVERROR_EOF)goto done;
    if((ret=avcodec_send_packet(cc,NULL))<0)goto done;
    if((ret=drain(&d,cc,frame))<0)goto done;
    do{ret=emit(&d,NULL);}while(ret>0);
    if(ret<0)goto done;
    if(!d.bytes){ret=AVERROR_INVALIDDATA;goto done;}
    if(d.bytes&1)fputc(0,d.out);
    ret=header(&d);if(fflush(d.out)&&ret>=0)ret=AVERROR(EIO);
done:
    if(d.out&&fclose(d.out)&&ret>=0)ret=AVERROR(EIO);
    if(ret<0)remove(dst);
    swr_free(&d.swr);av_channel_layout_uninit(&d.layout);
    av_frame_free(&frame);av_packet_free(&pkt);avcodec_free_context(&cc);
    avformat_close_input(&ic);av_dict_free(&opts);return ret;
}
JNIEXPORT jstring JNICALL Java_com_ourmusic_player_NativeAudioBridge_convert(JNIEnv *env,jclass clazz,jstring input,jstring output){
    (void)clazz;
    const char *src=(*env)->GetStringUTFChars(env,input,NULL);
    const char *dst=(*env)->GetStringUTFChars(env,output,NULL);
    int r=src&&dst?convert(src,dst):AVERROR(ENOMEM);
    if(src)(*env)->ReleaseStringUTFChars(env,input,src);
    if(dst)(*env)->ReleaseStringUTFChars(env,output,dst);
    if(r>=0)return NULL;
    char err[256];av_strerror(r,err,sizeof(err));return (*env)->NewStringUTF(env,err);
}
JNIEXPORT jstring JNICALL Java_com_ourmusic_player_NativeAudioBridge_version(JNIEnv *env,jclass clazz){
    (void)clazz;return (*env)->NewStringUTF(env,av_version_info());
}
