package com.ourmusic.player;

final class NativeAudioBridge {
    static final boolean AVAILABLE;
    static {boolean loaded=false;try{System.loadLibrary("ourffmpeg");loaded=true;}catch(LinkageError ignored){}AVAILABLE=loaded;}
    static native String convert(String input,String output);
    static native String version();
    private NativeAudioBridge(){}
}
