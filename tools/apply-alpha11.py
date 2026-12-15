"""Apply the independent Alpha 11 local-library UI on top of the existing build.
Preserves GlassLens, SwipeNav, NavGlyph and the glass shell. No third-party APK
code, private endpoints, VPN credentials, or access-control bypasses.
"""
from pathlib import Path
import re
import sys

root = Path(sys.argv[1])
p = root / "app/src/main/java/com/ourmusic/player/MainActivity.java"
s = p.read_text(encoding="utf-8")

# Ignore braces in strings and comments when finding the method end.
tokens = re.compile(r"""//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|[{}]""")
def replace_method(source, signature, body):
    if source.count(signature) != 1:
        raise ValueError("Expected one method: " + signature)
    start = source.index(signature)
    opening = source.index("{", start)
    depth = 0
    for token in tokens.finditer(source, opening):
        if token.group() == "{":
            depth += 1
        elif token.group() == "}":
            depth -= 1
            if depth == 0:
                return source[:start] + body + source[token.end():]
    raise ValueError("Unclosed method: " + signature)

s = replace_method(s, "private String apiKey()", 'private String apiKey(){return "";}')
s = replace_method(s, "private void configureMusic()", '''private void configureMusic(){
    toast("이 빌드는 YouTube 검색 API를 사용하지 않습니다.");
}''')
s = replace_method(s, "private void home()", '''private void home(){
    title("OUR MUSIC","내 음악 · 독립형 플레이어");
    page.addView(button("기기 음악 가져오기",this::pick));gap(page,12);
    section("즐겨찾기");
    ArrayList<Track> liked=new ArrayList<>(favorites.values());
    if(liked.isEmpty())page.addView(txt("즐겨찾기한 곡이 없습니다.",13,MUTED,false));
    else speedGrid(new ArrayList<>(liked.subList(0,Math.min(8,liked.size()))));
    section("내 보관함 · "+library.size()+"곡");
    ArrayList<Track> tracks=new ArrayList<>(library);
    if(tracks.isEmpty())page.addView(txt("기기에서 음악 파일을 추가하세요.",13,MUTED,false));
    else rows(new ArrayList<>(tracks.subList(0,Math.min(30,tracks.size()))));
    gap(page,8);page.addView(button("전체 음악 검색",()->select(1,true)));
}''')
s = replace_method(s, "private void search()", '''private void search(){
    title("검색","기기 음원 · 공개 음원");
    EditText input=new EditText(this);input.setSingleLine(true);
    input.setTextColor(WHITE);input.setHintTextColor(MUTED);
    input.setHint("곡명 또는 아티스트");input.setText(query);
    input.setBackground(glass(20,false));pad(input,14,10);
    page.addView(input,new LinearLayout.LayoutParams(-1,dp(54)));gap(page,8);
    Runnable find=()->{query=input.getText().toString().trim();renderPage(false);};
    page.addView(button("내 음악 검색",find));
    input.setOnEditorActionListener((v,id,e)->{find.run();return true;});
    String q=query.trim().toLowerCase(Locale.ROOT);
    ArrayList<Track> local=new ArrayList<>();
    for(Track t:library)if((t.title+" "+t.artist).toLowerCase(Locale.ROOT).contains(q))local.add(t);
    local.sort((a,b)->a.title.compareToIgnoreCase(b.title));
    section("내 음악 · "+local.size()+"곡");
    if(local.isEmpty())page.addView(txt("일치하는 음원이 없습니다.",13,MUTED,false));
    else rows(local);
    section("Audius · 공개 스트리밍");
    page.addView(button("공개 음원 검색",()->{query=input.getText().toString().trim();searchAudius(query);}));
    page.addView(txt(audiusStatus,13,MUTED,false));rows(new ArrayList<>(audiusResults));
}''')
s = replace_method(s, "private void searchMusic()", '''private void searchMusic(){
    if(query.trim().isEmpty()){renderPage(false);return;}
    searchAudius(query.trim());
}''')
s = replace_method(s, "private void browse()", '''private void browse(){
    title("둘러보기","내 음악 컬렉션");
    java.util.TreeMap<String,ArrayList<Track>> artists=new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    for(Track t:library){
        String artist=t.artist==null||t.artist.trim().isEmpty()?"알 수 없는 아티스트":t.artist;
        ArrayList<Track> list=artists.get(artist);
        if(list==null){list=new ArrayList<>();artists.put(artist,list);}
        list.add(t);
    }
    if(artists.isEmpty())page.addView(button("음악 파일 추가",this::pick));
    for(java.util.Map.Entry<String,ArrayList<Track>> e:artists.entrySet()){
        section(e.getKey()+" · "+e.getValue().size()+"곡");
        rows(e.getValue());
    }
}''')
s = replace_method(s, "private void connectionSettings()", '''private void connectionSettings(){
    android.media.AudioManager manager=(android.media.AudioManager)getSystemService(AUDIO_SERVICE);
    StringBuilder report=new StringBuilder("기기 음원 · Audius 공개 음원\\nYouTube 검색 API 비활성화\\n\\n출력 장치 (지원 규격, 실제 출력 형식 아님)\\n");
    if(manager!=null){
        for(android.media.AudioDeviceInfo d:manager.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS)){
            report.append(d.getProductName()).append(" (").append(d.getType()).append(")\\n");
            int[] rates=d.getSampleRates();
            report.append("샘플레이트: ").append(rates.length==0?"장치 협상":java.util.Arrays.toString(rates)).append(" Hz\\n");
            report.append("인코딩: ").append(java.util.Arrays.toString(d.getEncodings())).append("\\n\\n");
        }
    }
    new AlertDialog.Builder(this).setTitle("오디오 및 음원").setMessage(report.toString()).setPositiveButton("닫기",null).show();
}''')
s = s.replace("OUR MUSIC · V1.9.5", "OUR MUSIC · V2.0 Alpha 11")
p.write_text(s, encoding="utf-8")

p = root / "app/build.gradle"
s = p.read_text(encoding="utf-8")
old = "versionCode 116; versionName '1.9.5'"
if s.count(old) != 1:
    raise ValueError("Unexpected base version")
p.write_text(s.replace(old, "versionCode 117; versionName '2.0-alpha11'"), encoding="utf-8")
print("Alpha 11 prototype patch applied. Existing glass engine left untouched.")
