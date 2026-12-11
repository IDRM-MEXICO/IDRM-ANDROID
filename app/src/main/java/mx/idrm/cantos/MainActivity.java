package mx.idrm.cantos;

import android.app.Activity;
import android.os.Bundle;
import android.content.Intent;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.net.Uri;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.IOException;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.view.WindowManager;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.view.ViewGroup;
import androidx.core.view.WindowCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import android.webkit.JavascriptInterface;

public class MainActivity extends Activity {
    private static String localAssetMime(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (lower.endsWith(".html")) return "text/html";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".js")) return "application/javascript";
        if (lower.endsWith(".json")) return "application/json";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        return "text/plain";
    }
    private WebView web;
    private final java.util.concurrent.ExecutorService updates = java.util.concurrent.Executors.newSingleThreadExecutor();
    private boolean updateBusy, updateChecked;
    private int installedVersion(){try{return getPackageManager().getPackageInfo(getPackageName(),0).versionCode;}catch(Exception e){throw new IllegalStateException(e);}}
    @Override protected void onResume(){super.onResume();if(updateChecked && !updateBusy && pendingApk==null)checkUpdate(false);}

    private int offeredVersion;
    private String offeredUrl, offeredHash;
    private File pendingApk;
    private boolean requiredUpdate;
    private String offeredNotes="";
    private void restoreUpdateGate(){
        android.content.SharedPreferences prefs=getSharedPreferences("required_update",0);
        offeredVersion=prefs.getInt("version",0);
        if(offeredVersion>installedVersion()){requiredUpdate=true;offeredUrl=prefs.getString("url",null);offeredHash=prefs.getString("hash",null);offeredNotes=prefs.getString("notes","");updateEvent("available","",offeredVersion,offeredNotes);}
        else {requiredUpdate=false;prefs.edit().clear().apply();}
    }
    private static final String UPDATE_FEED = "https://raw.githubusercontent.com/IDRM-MEXICO/IDRM-ANDROID/main/update.json";
    private void updateEvent(String type, String message, int number, String notes) {
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript("window.idrmUpdateEvent && idrmUpdateEvent("+org.json.JSONObject.quote(type)+","+org.json.JSONObject.quote(message)+","+number+","+org.json.JSONObject.quote(notes)+")", null); });
    }
    private java.net.HttpURLConnection connection(String url) throws Exception {
        java.net.URL u = new java.net.URL(url);
        if (!"https".equals(u.getProtocol())) throw new IOException("HTTPS requerido");
        java.net.HttpURLConnection c = (java.net.HttpURLConnection)u.openConnection();
        c.setConnectTimeout(15000); c.setReadTimeout(30000); c.setUseCaches(false); return c;
    }
    private org.json.JSONObject readUpdateJson(String url) throws Exception {
        java.net.HttpURLConnection c=connection(url);
        c.setRequestProperty("Accept","application/json");
        c.setRequestProperty("User-Agent","IDRM-Android");
        c.setRequestProperty("Cache-Control","no-cache");
        try(InputStream in=c.getInputStream(); java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream()) {
            byte[] b=new byte[4096]; int n;
            while((n=in.read(b))!=-1){if(out.size()+n>1048576)throw new IOException();out.write(b,0,n);}
            return new org.json.JSONObject(out.toString("UTF-8"));
        } finally {c.disconnect();}
    }
    private org.json.JSONObject releaseManifest() throws Exception {
        org.json.JSONObject release=readUpdateJson("https://api.github.com/repos/IDRM-MEXICO/IDRM-ANDROID/releases/latest");
        if(release.getBoolean("draft") || release.getBoolean("prerelease"))throw new IOException();
        String tag=release.getString("tag_name");
        if(!tag.matches("V[1-9][0-9]{0,9}"))throw new IOException();
        int version=Integer.parseInt(tag.substring(1));
        String name="IDRM.MIN.ELIMELETH.L.C.apk";
        String url="https://github.com/IDRM-MEXICO/IDRM-ANDROID/releases/download/"+tag+"/"+name;
        org.json.JSONArray assets=release.getJSONArray("assets");
        org.json.JSONObject match=null;
        for(int i=0;i<assets.length();i++){
            org.json.JSONObject a=assets.getJSONObject(i);
            if(name.equals(a.optString("name"))){if(match!=null)throw new IOException();match=a;}
        }
        if(match==null || !"uploaded".equals(match.optString("state")) || !url.equalsIgnoreCase(match.optString("browser_download_url")) || match.optLong("size")<=0 || match.optLong("size")>150L*1024*1024)throw new IOException();
        String digest=match.optString("digest","");
        if(!digest.matches("sha256:[a-fA-F0-9]{64}"))throw new IOException();
        return new org.json.JSONObject().put("versionCode",version).put("apkUrl",url).put("sha256",digest.substring(7)).put("notes",release.optString("body","Mejoras de funcionamiento."));
    }
    private void checkUpdate(boolean manual) {
        if (updateBusy) return;
        updateBusy=true;
        if (manual && !requiredUpdate) updateEvent("checking","Buscando actualizaciones…",0,"");
        updates.execute(() -> {
            try {
                org.json.JSONObject data;
                try { data=releaseManifest(); }
                catch(Exception unavailable) { data=readUpdateJson(UPDATE_FEED+"?t="+System.currentTimeMillis()); }
                int version=data.getInt("versionCode"); String url=data.getString("apkUrl"), hash=data.getString("sha256");
                int installed=installedVersion();
                if(version>installed){
                    if(!url.startsWith("https://github.com/IDRM-MEXICO/IDRM-ANDROID/releases/download/") || !hash.matches("[a-fA-F0-9]{64}"))throw new IOException();
                    String notes=data.optString("notes","Mejoras de funcionamiento.");
                    runOnUiThread(()->{offeredVersion=version;offeredUrl=url;offeredHash=hash;offeredNotes=notes;requiredUpdate=true;pendingApk=null;getSharedPreferences("required_update",0).edit().putInt("version",version).putString("url",url).putString("hash",hash).putString("notes",notes).commit();updateEvent("available","",version,notes);});
                } else if(manual && requiredUpdate) updateEvent("available","",offeredVersion,offeredNotes);
                else if(manual && !requiredUpdate) updateEvent("current","Ya tienes la versión más reciente. Instalada: "+installed+". Servidor: "+version+".",installed,"");
            } catch(Exception e){if(manual || requiredUpdate)updateEvent("error","No se pudo consultar la actualización. Comprueba tu conexión y vuelve a intentar.",0,"");}
            finally {runOnUiThread(()->updateBusy=false);}
        });
    }
    private void downloadUpdate(){
        if(updateBusy || offeredUrl==null)return;
        updateBusy=true; updateEvent("progress","Descargando actualización…",0,"");
        updates.execute(()->{
            File out=new File(getCacheDir(),"shared/update/IDRM MIN.ELIMELETH.L.C.apk");
            try {
                if(!out.getParentFile().exists()&&!out.getParentFile().mkdirs())throw new IOException();
                java.net.HttpURLConnection c=connection(offeredUrl);
                java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
                long total=c.getContentLengthLong(), count=0; int last=-1;
                try(InputStream in=c.getInputStream();FileOutputStream os=new FileOutputStream(out)){
                    byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1){count+=n;if(count>150L*1024*1024)throw new IOException();os.write(b,0,n);digest.update(b,0,n);int pct=total>0?(int)(count*100/total):0;if(pct!=last){last=pct;updateEvent("progress","Descargando actualización…",pct,"");}}
                }finally{c.disconnect();}
                StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(java.util.Locale.US,"%02x",b&255));
                if(!hex.toString().equalsIgnoreCase(offeredHash))throw new IOException();
                android.content.pm.PackageManager pm=getPackageManager();
                android.content.pm.PackageInfo apk=pm.getPackageArchiveInfo(out.getAbsolutePath(),android.content.pm.PackageManager.GET_SIGNATURES);
                android.content.pm.PackageInfo installed=pm.getPackageInfo(getPackageName(),android.content.pm.PackageManager.GET_SIGNATURES);
                if(apk==null||!getPackageName().equals(apk.packageName)||apk.versionCode!=offeredVersion||!java.util.Arrays.equals(apk.signatures,installed.signatures))throw new IOException();
                runOnUiThread(()->{pendingApk=out;updateEvent("ready","Descarga verificada. Confirma la instalación.",100,"");installUpdate();});
            }catch(Exception e){out.delete();updateEvent("error","No se pudo descargar o verificar el APK. Intenta nuevamente.",0,"");}
            finally{runOnUiThread(()->updateBusy=false);}
        });
    }
    private void installUpdate(){
        if(pendingApk==null||!pendingApk.exists())return;
        try{
            if(android.os.Build.VERSION.SDK_INT>=26&&!getPackageManager().canRequestPackageInstalls()){
                updateEvent("permission","Autoriza instalar aplicaciones de esta fuente y vuelve a IDRM.",100,"");
                startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+getPackageName())));return;
            }
            Uri uri=FileProvider.getUriForFile(this,getPackageName()+".fileprovider",pendingApk);
            startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(Exception e){updateEvent("error","No se pudo abrir el instalador.",0,"");}
    }

    private FrameLayout root;
    private void syncSystemBars(boolean light, boolean home) {
        syncSystemBars169(light, home, "");
    }
    private void syncSystemBars169(boolean light, boolean home, String profile) {
        String background = light ? "#FFFFFF" : (home ? "#001329" : "#101114");
        if (light && !home) {
            if ("menu".equals(profile)) background = "#ECD5E1";
            else if ("reading".equals(profile)) background = "#EAD7E2";
            else if ("locator".equals(profile)) background = "#EFDEE8";
        }
        int color = android.graphics.Color.parseColor(background);
        if (root != null) root.setBackgroundColor(color);
        getWindow().setStatusBarColor(color);
        getWindow().setNavigationBarColor(color);
        if (android.os.Build.VERSION.SDK_INT >= 28) getWindow().setNavigationBarDividerColor(color);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        androidx.core.view.WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        controller.setAppearanceLightStatusBars(light);
        controller.setAppearanceLightNavigationBars(light);
    }
    private boolean notesReady;
    private final java.util.ArrayDeque<String> pendingNotes = new java.util.ArrayDeque<>();
    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setSupportZoom(true);
        settings.setAllowFileAccess(true);
        web.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                if ("https://appassets.androidplatform.net/assets/index.html".equals(url)) { notesReady = true; deliverNotes(); if(!updateChecked){updateChecked=true;restoreUpdateGate();checkUpdate(false);} }
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (!"https".equals(uri.getScheme()) || !"appassets.androidplatform.net".equals(uri.getHost())) return null;
                String path = uri.getPath();
                if (path == null || !path.startsWith("/assets/")) return null;
                String name = path.substring("/assets/".length());
                if (name.isEmpty() || name.contains("..") || name.startsWith("/")) return null;
                String mime = localAssetMime(name);
                try {
                    InputStream stream = getAssets().open(name);
                    // Images are binary; only textual resources need an encoding.
                    return new WebResourceResponse(mime, mime.startsWith("image/") ? null : "UTF-8",
                            200, "OK", java.util.Collections.singletonMap("Cache-Control", "no-store"), stream);
                } catch (IOException e) {
                    return null;
                }
            }
        });
        web.setWebChromeClient(new WebChromeClient());
        web.addJavascriptInterface(new Object() {
            @JavascriptInterface public int installedVersion(){return MainActivity.this.installedVersion();}
            @JavascriptInterface public void checkUpdates(){runOnUiThread(()->checkUpdate(true));}
            @JavascriptInterface public void downloadUpdate(){runOnUiThread(()->MainActivity.this.downloadUpdate());}
            @JavascriptInterface public void installUpdate(){runOnUiThread(()->MainActivity.this.installUpdate());}
            @JavascriptInterface public void syncTheme(boolean light, boolean home) {
                runOnUiThread(() -> syncSystemBars(light, home));
            }
            @JavascriptInterface public void syncTheme169(boolean light, boolean home, String profile) {
                runOnUiThread(() -> syncSystemBars169(light, home, profile));
            }
            @JavascriptInterface public void openMinisterWhatsApp() {
                runOnUiThread(() -> {
                    String number = "529831370630";
                    try {
                        // Android resolves this directly in WhatsApp when installed.
                        Intent direct = new Intent(Intent.ACTION_VIEW, Uri.parse("whatsapp://send?phone=" + number));
                        startActivity(direct);
                    } catch (Exception missingWhatsApp) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://api.whatsapp.com/send?phone=" + number)));
                        } catch (Exception e) {
                            android.widget.Toast.makeText(MainActivity.this, "No se pudo abrir WhatsApp", android.widget.Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
            @JavascriptInterface public void openMinisterLocation() {
                runOnUiThread(() -> {
                    Uri mapsLink = Uri.parse("https://maps.app.goo.gl/Bq9831YWGvWxGokw5");
                    try {
                        // Prefer Google Maps, preserving the exact shared location link.
                        Intent maps = new Intent(Intent.ACTION_VIEW, mapsLink);
                        maps.setPackage("com.google.android.apps.maps");
                        startActivity(maps);
                    } catch (Exception missingMaps) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, mapsLink));
                        } catch (Exception e) {
                            android.widget.Toast.makeText(MainActivity.this, "No se pudo abrir la ubicación", android.widget.Toast.LENGTH_LONG).show();
                        }
                    }
                });
            }
            @JavascriptInterface public void openAudioTopics() {
                runOnUiThread(() -> {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://drive.google.com/drive/folders/1ouzy0tWc3gLdDgZT0eDknDd0I0egm0TY")));
                    } catch (Exception e) {
                        android.widget.Toast.makeText(MainActivity.this, "No se pudo abrir Temas en Audio", android.widget.Toast.LENGTH_LONG).show();
                    }
                });
            }
            @JavascriptInterface public void openWhatsAppGroup() {
                runOnUiThread(() -> {
                    try {
                        Uri link = Uri.parse("https://chat.whatsapp.com/FXZ53zVjoa0KrDRzCSu4NH?s=sh&p=a&iam=2");
                        startActivity(new Intent(Intent.ACTION_VIEW, link));
                    } catch (Exception e) {
                        android.widget.Toast.makeText(MainActivity.this, "No se pudo abrir el enlace de WhatsApp", android.widget.Toast.LENGTH_LONG).show();
                    }
                });
            }
            @JavascriptInterface public void shareApk(String target) {
                runOnUiThread(() -> {
                    try {
                        File out = new File(getCacheDir(), "shared/IDRM MIN. ELIMELETH L.C.apk");
                        File dir = out.getParentFile();
                        if (dir != null && !dir.exists() && !dir.mkdirs()) throw new IOException("No se pudo crear carpeta");
                        try (InputStream in = new FileInputStream(getApplicationInfo().sourceDir);
                             FileOutputStream os = new FileOutputStream(out)) {
                            byte[] buf = new byte[65536]; int n;
                            while ((n = in.read(buf)) != -1) os.write(buf, 0, n);
                        }
                        Uri uri = FileProvider.getUriForFile(MainActivity.this, getPackageName() + ".fileprovider", out);
                        Intent send = new Intent(Intent.ACTION_SEND);
                        send.setType("application/vnd.android.package-archive");
                        send.putExtra(Intent.EXTRA_STREAM, uri);
                        send.setClipData(android.content.ClipData.newUri(getContentResolver(), "IDRM MIN. ELIMELETH L.C.apk", uri));
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        sendToTarget(send, target, "Compartir IDRM");
                    } catch (Exception e) {
                        android.widget.Toast.makeText(MainActivity.this, "No se pudo compartir la APK", android.widget.Toast.LENGTH_LONG).show();
                    }
                });
            }
            @JavascriptInterface public void exportNotes(String text) { exportNotesTo(text, "system"); }
            @JavascriptInterface public void exportNotesTo(String text, String target) {
                runOnUiThread(() -> {
                    try {
                        File dir = new File(getCacheDir(), "shared");
                        if (!dir.exists() && !dir.mkdirs()) throw new IOException();
                        File out = new File(dir, ("IDRM-respaldo".equals(new org.json.JSONObject(text).optString("format")) ? "IDRM_Respaldo_" : ("IDRM-correcciones".equals(new org.json.JSONObject(text).optString("format")) ? "IDRM_Correcciones_Cantos_" : "IDRM_Apuntes_")) + System.currentTimeMillis() + ".idrm");
                        try (FileOutputStream os = new FileOutputStream(out)) { os.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
                        Uri uri = FileProvider.getUriForFile(MainActivity.this, getPackageName()+".fileprovider", out);
                        Intent send = new Intent(Intent.ACTION_SEND).setType("application/vnd.idrm.notes+json");
                        send.putExtra(Intent.EXTRA_STREAM, uri);
                        send.setClipData(android.content.ClipData.newUri(getContentResolver(), out.getName(), uri));
                        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        sendToTarget(send, target, "Compartir archivo IDRM");
                    } catch (Exception e) { notesError(); }
                });
            }
            @JavascriptInterface public void importNotes() {
                runOnUiThread(() -> {
                    try { Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*");
                        pick.addCategory(Intent.CATEGORY_OPENABLE); startActivityForResult(pick, 851);
                    } catch (Exception e) { notesError(); }
                });
            }
            @JavascriptInterface public void copyText(String text) {
                runOnUiThread(() -> {
                    android.content.ClipboardManager clipboard = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (clipboard != null) {
                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Texto bíblico", text));
                        android.widget.Toast.makeText(MainActivity.this, "Texto bíblico copiado", android.widget.Toast.LENGTH_SHORT).show();
                    }
                });
            }
            @JavascriptInterface public void share(String text) { shareTo(text, "system"); }
            @JavascriptInterface public void shareTo(String text, String target) {
                runOnUiThread(() -> {
                    Intent intent = new Intent(Intent.ACTION_SEND);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_TEXT, text);
                    sendToTarget(intent, target, "Compartir texto bíblico");
                });
            }
        }, "IDRM");
        // Android 15+: respeta las barras del sistema incluso con navegación por gestos.
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        root = new FrameLayout(this);
        FrameLayout.LayoutParams webParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(web, webParams);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) web.getLayoutParams();
            if (params.topMargin != bars.top || params.bottomMargin != bars.bottom
                    || params.leftMargin != bars.left || params.rightMargin != bars.right) {
                params.setMargins(bars.left, bars.top, bars.right, bars.bottom);
                web.setLayoutParams(params);
            }
            return insets;
        });
        setContentView(root);
        syncSystemBars(false, true);
        ViewCompat.requestApplyInsets(root);
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
        handleNotesIntent(getIntent());
    }
    private void sendToTarget(Intent send, String target, String title) {
        if ("whatsapp".equals(target)) {
            for (String pkg : new String[]{"com.whatsapp", "com.whatsapp.w4b"}) {
                try {
                    Intent direct = new Intent(send).setPackage(pkg);
                    if ("application/vnd.idrm.notes+json".equals(direct.getType())) direct.setType("application/octet-stream");
                    startActivity(direct); return;
                } catch (android.content.ActivityNotFoundException | SecurityException ignored) { }
            }
        }
        try { startActivity(Intent.createChooser(send, title)); }
        catch (Exception e) { notesError(); }
    }
    private void notesError() {
        runOnUiThread(() -> {
            if (notesReady && web != null) web.evaluateJavascript("window.idrmFileError142 && idrmFileError142()", null);
            else android.widget.Toast.makeText(this, "No se pudo abrir el archivo IDRM", android.widget.Toast.LENGTH_LONG).show();
        });
    }
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != 851 || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        readNotes(data.getData());
    }
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent); setIntent(intent); handleNotesIntent(intent);
    }
    private void handleNotesIntent(Intent intent) {
        if (intent == null) return;
        Uri uri = null;
        if (Intent.ACTION_VIEW.equals(intent.getAction())) uri = intent.getData();
        else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            uri = intent.getParcelableExtra(Intent.EXTRA_STREAM);
            if (uri == null && intent.getClipData() != null && intent.getClipData().getItemCount() > 0)
                uri = intent.getClipData().getItemAt(0).getUri();
        }
        if (uri != null) {
            readNotes(uri);
            setIntent(new Intent(this, MainActivity.class));
        }
    }
    private void deliverNotes() {
        if (!notesReady || web == null) return;
        while (!pendingNotes.isEmpty()) web.evaluateJavascript("receiveNotesBackup("+org.json.JSONObject.quote(pendingNotes.remove())+")", null);
    }
    private void readNotes(Uri uri) {
        if (!"content".equals(uri.getScheme()) && !"file".equals(uri.getScheme())) { notesError(); return; }
        if ("file".equals(uri.getScheme())) {
            try {
                String path = new File(uri.getPath()).getCanonicalPath();
                String external = android.os.Environment.getExternalStorageDirectory().getCanonicalPath();
                if (!path.startsWith(external + File.separator) || !path.toLowerCase(java.util.Locale.ROOT).endsWith(".idrm")) { notesError(); return; }
            } catch (Exception e) { notesError(); return; }
        }
        try (InputStream in = getContentResolver().openInputStream(uri); java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream()) {
            if (in == null) throw new IOException();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) != -1) { if (out.size()+n > 8*1024*1024) throw new IOException(); out.write(buf,0,n); }
            String text = new String(out.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            pendingNotes.add(text); deliverNotes();
        } catch (Exception e) { notesError(); }
    }
    @Override public void onBackPressed() {
        if(requiredUpdate)return;
        web.evaluateJavascript("window.idrmBack && window.idrmBack()", null);
    }
    @Override protected void onDestroy() {
        updates.shutdownNow();
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
