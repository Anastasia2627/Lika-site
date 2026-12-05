package ua.likastar;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.webkit.*;
import android.widget.Toast;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String HOST = "lika.local";
    private static final int MIC = 40, PICK = 41, EXPORT = 42;
    private String pendingBackup;
    private WebView web;
    private PermissionRequest pending;
    private ValueCallback<Uri[]> fileCallback;
    private TextToSpeech tts;
    private volatile boolean speechReady = false;
    private boolean alive = true;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setStatusBarColor(Color.rgb(255,248,238));
        getWindow().setNavigationBarColor(Color.rgb(255,248,238));
        getWindow().getDecorView().setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(255,248,238));
        setContentView(web);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        web.addJavascriptInterface(new Bridge(), "LikaNative");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !isLocal(r.getUrl());
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (isLocal(u) && ("/index.html".equals(u.getPath()) || "/".equals(u.getPath()))) {
                    try { return new WebResourceResponse("text/html", "UTF-8", getAssets().open("index.html")); }
                    catch (IOException e) { return blocked(); }
                }
                if ("blob".equals(u.getScheme()) || "data".equals(u.getScheme()) || "content".equals(u.getScheme())) return null;
                return blocked();
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(PermissionRequest request) {
                runOnUiThread(() -> {
                    if (!isLocal(request.getOrigin()) || !alive) { request.deny(); return; }
                    boolean audio = false;
                    for (String resource : request.getResources()) if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) audio = true;
                    if (!audio) { request.deny(); return; }
                    if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) grantMic(request);
                    else {
                        if (pending != null) pending.deny();
                        pending = request;
                        requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC);
                    }
                });
            }
            @Override public void onPermissionRequestCanceled(PermissionRequest request) { if (pending == request) pending = null; }
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                boolean json = false;
                for (String type : params.getAcceptTypes()) if (type != null && (type.contains("json") || type.equals(".json"))) json = true;
                Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(json ? "*/*" : "audio/*").addCategory(Intent.CATEGORY_OPENABLE);
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try { startActivityForResult(intent, PICK); }
                catch (ActivityNotFoundException e) { callback.onReceiveValue(null); fileCallback = null; Toast.makeText(MainActivity.this,"Не вдалося відкрити файли",Toast.LENGTH_SHORT).show(); }
                return true;
            }
        });
        tts = new TextToSpeech(this, status -> {
            if (!alive || tts == null || status != TextToSpeech.SUCCESS) return;
            Locale uk = Locale.forLanguageTag("uk-UA");
            java.util.Set<android.speech.tts.Voice> voices = tts.getVoices();
            if (voices != null) for (android.speech.tts.Voice voice : voices) {
                if (voice.getLocale().getLanguage().equals(uk.getLanguage()) && !voice.isNetworkConnectionRequired()) {
                    speechReady = tts.setVoice(voice) == TextToSpeech.SUCCESS;
                    if (speechReady) break;
                }
            }
            tts.setSpeechRate(.95f);
        });
        web.loadUrl("https://"+HOST+"/index.html");
    }
    private static boolean isLocal(Uri u) { return u != null && "https".equals(u.getScheme()) && HOST.equals(u.getHost()) && (u.getPort()==-1 || u.getPort()==443); }
    private static WebResourceResponse blocked() { return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",java.util.Collections.emptyMap(),new ByteArrayInputStream(new byte[0])); }
    private void grantMic(PermissionRequest r) { r.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE}); }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] result) {
        super.onRequestPermissionsResult(request, permissions, result);
        if (request == MIC && pending != null) {
            PermissionRequest p = pending; pending = null;
            if (result.length > 0 && result[0] == PackageManager.PERMISSION_GRANTED) grantMic(p); else p.deny();
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request,result,data);
        if(request == EXPORT) {
            String json=pendingBackup; pendingBackup=null;
            if(result==RESULT_OK && data!=null && data.getData()!=null && json!=null) {
                try(java.io.OutputStream out=getContentResolver().openOutputStream(data.getData(),"w")){
                    if(out==null)throw new IOException("No stream");
                    out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    backupResult("Копію збережено.");
                } catch(Exception e){backupResult("Не вдалося зберегти копію.");}
            } else backupResult("Збереження скасовано.");
            return;
        }
        if (request != PICK || fileCallback == null) return;
        Uri[] selected = null;
        if (result == RESULT_OK && data != null) {
            if (data.getClipData()!=null) { selected = new Uri[data.getClipData().getItemCount()]; for(int i=0;i<selected.length;i++) selected[i]=data.getClipData().getItemAt(i).getUri(); }
            else if (data.getData()!=null) selected = new Uri[]{data.getData()};
        }
        fileCallback.onReceiveValue(selected); fileCallback=null;
    }
    private void backupResult(String message) {
        if(web!=null)web.evaluateJavascript("window.likaBackupResult && window.likaBackupResult("+org.json.JSONObject.quote(message)+")",null);
    }
    private class Bridge {
        @JavascriptInterface public void exportBackup(String json) {
            if(json==null||json.length()>100000)return;
            runOnUiThread(()->{
                if(!alive || pendingBackup!=null)return;
                pendingBackup=json;
                Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE);
                intent.putExtra(Intent.EXTRA_TITLE,"LikaStar-progress.json");
                try{startActivityForResult(intent,EXPORT);}
                catch(ActivityNotFoundException e){pendingBackup=null;backupResult("Не вдалося відкрити сховище.");}
            });
        }
        @JavascriptInterface public boolean hasVoice() { return speechReady; }
        @JavascriptInterface public void speak(String line) { runOnUiThread(() -> { if (alive && speechReady && tts != null) tts.speak(line, TextToSpeech.QUEUE_FLUSH, null, "praise"); }); }
        @JavascriptInterface public void stopSpeech() { runOnUiThread(() -> { if (tts != null) tts.stop(); }); }
        @JavascriptInterface public void exitApp() { runOnUiThread(() -> finish()); }
    }
    @Override protected void onStop() { if (web!=null) web.evaluateJavascript("window.likaPause && window.likaPause()",null); if(tts!=null)tts.stop(); super.onStop(); }
    @Override public void onBackPressed() { if(web!=null)web.evaluateJavascript("window.likaBack && window.likaBack()",null); else super.onBackPressed(); }
    @Override protected void onDestroy() { alive=false; if(pending!=null){pending.deny();pending=null;} if(fileCallback!=null){fileCallback.onReceiveValue(null);fileCallback=null;} if(tts!=null){tts.stop();tts.shutdown();} if(web!=null){web.removeJavascriptInterface("LikaNative");web.destroy();web=null;} super.onDestroy(); }
}
