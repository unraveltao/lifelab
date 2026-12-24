package com.unravel.lifelab;
import android.app.Activity;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.AtomicFile;
import android.util.Base64;
import android.webkit.*;
import android.view.*;
import android.widget.FrameLayout;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

public class MainActivity extends Activity {
 private WebView web;
 private ValueCallback<Uri[]> chooser;
 private String pendingExport;
 private static final int FILE=101, IMPORT=102, EXPORT=103;
 private static final int MAX=48*1024*1024;
 private AtomicFile store;
 private final String origin="https://lifelab.local/";
 @Override public void onCreate(Bundle b) {
  super.onCreate(b);
  store=new AtomicFile(new File(getFilesDir(),"lifelab.json"));
  web=new WebView(this);
  FrameLayout root=new FrameLayout(this);
  root.addView(web,new FrameLayout.LayoutParams(-1,-1));
  setContentView(root);
  if(android.os.Build.VERSION.SDK_INT>=35) root.setOnApplyWindowInsetsListener((v,insets)->{
    android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
    v.setPadding(bars.left,bars.top,bars.right,bars.bottom); return insets;
  });
  WebSettings w=web.getSettings(); w.setJavaScriptEnabled(true); w.setDomStorageEnabled(true);
  w.setAllowFileAccess(false); w.setAllowContentAccess(true);
  w.setBlockNetworkLoads(true); w.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  web.setWebViewClient(new WebViewClient(){
   @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest req){return !req.getUrl().toString().startsWith(origin);}
   @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest req){
    Uri u=req.getUrl(); if(!"https".equals(u.getScheme())||!"lifelab.local".equals(u.getHost())) return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",null,new ByteArrayInputStream(new byte[0]));
    String p=u.getPath(); if(p==null||p.equals("/"))p="/index.html";
    if(!p.matches("/[A-Za-z0-9_.-]+"))return null;
    try {String mime=p.endsWith(".js")?"application/javascript":p.endsWith(".css")?"text/css":p.endsWith(".html")?"text/html":"application/octet-stream";
      return new WebResourceResponse(mime,"UTF-8",getAssets().open(p.substring(1)));
    } catch(IOException e){return new WebResourceResponse("text/plain","UTF-8",404,"Not found",null,new ByteArrayInputStream(new byte[0]));}
   }
  });
  web.setWebChromeClient(new WebChromeClient(){
   @Override public boolean onShowFileChooser(WebView v,ValueCallback<Uri[]> cb,FileChooserParams params){
    if(chooser!=null) chooser.onReceiveValue(null); chooser=cb;
    Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT); i.setType("*/*"); i.addCategory(Intent.CATEGORY_OPENABLE);
    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,params.getMode()==FileChooserParams.MODE_OPEN_MULTIPLE);
    i.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/pdf","image/*","text/plain","text/markdown"});
    try{startActivityForResult(i,FILE);}catch(Exception e){chooser.onReceiveValue(null);chooser=null;}return true;
   }
  });
  web.addJavascriptInterface(new Bridge(),"LifeNative");
  web.loadUrl(origin+"index.html");
 }
 private void callback(String kind,String payload){web.evaluateJavascript("window.nativeResult&&window.nativeResult("+JSONObject.quote(kind)+","+JSONObject.quote(payload)+")",null);}
 private static byte[] readLimited(InputStream input,int max)throws IOException{
  try(InputStream in=input;ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){if(out.size()+n>max)throw new IOException("File too large");out.write(buf,0,n);}return out.toByteArray();}
 }
 public class Bridge {
  @JavascriptInterface public String load(){try{return new String(store.readFully(),StandardCharsets.UTF_8);}catch(FileNotFoundException e){return "";}catch(Exception e){return "!ERROR!";}}
  private boolean write(AtomicFile target, byte[] bytes){
   FileOutputStream out=null;
   try {
    out=target.startWrite();
    out.write(bytes);
    target.finishWrite(out);
    return true;
   } catch(IOException e) {
    if(out!=null) target.failWrite(out);
    return false;
   }
  }
  private byte[] validatedBytes(String data) throws Exception {
   byte[] bytes=data.getBytes(StandardCharsets.UTF_8);
   if(bytes.length>MAX || new JSONObject(data).getInt("version")!=3) throw new IOException("Invalid database");
   return bytes;
  }
  @JavascriptInterface public synchronized boolean save(String data){
   try { return write(store,validatedBytes(data)); } catch(Exception e) { return false; }
  }
  @JavascriptInterface public synchronized boolean saveWithBackup(String expected,String data,String operation){
   try {
    final String fileName;
    if ("migration".equals(operation)) fileName="lifelab-before-v3-migration.json";
    else if ("restore".equals(operation)) fileName="lifelab-before-restore.json";
    else return false;
    byte[] next=validatedBytes(data);
    byte[] previous;
    try { previous=store.readFully(); } catch(FileNotFoundException e) { previous=new byte[0]; }
    if(!expected.equals(new String(previous,StandardCharsets.UTF_8))) return false;
    if(previous.length!=0 && !write(new AtomicFile(new File(getFilesDir(),fileName)),previous)) return false;
    return write(store,next);
   } catch(Exception e) { return false; }
  }
  @JavascriptInterface public void exportFile(String name,String data){runOnUiThread(()->{pendingExport=data;Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT);i.addCategory(Intent.CATEGORY_OPENABLE);i.setType(name.endsWith(".md")?"text/markdown":"application/json");i.putExtra(Intent.EXTRA_TITLE,name.replaceAll("[^A-Za-z0-9_.-]","_"));try{startActivityForResult(i,EXPORT);}catch(Exception e){pendingExport=null;callback("error","无法打开文件选择器 / File picker unavailable");}});}
  @JavascriptInterface public void importFile(){runOnUiThread(()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT);i.setType("*/*");i.addCategory(Intent.CATEGORY_OPENABLE);try{startActivityForResult(i,IMPORT);}catch(Exception e){callback("error","无法打开文件选择器 / File picker unavailable");}});}
  @JavascriptInterface public void openAttachment(String name,String mime,String data){
   runOnUiThread(()->{try{File dir=new File(getCacheDir(),"shared");dir.mkdirs();String safe=name.replaceAll("[^A-Za-z0-9_.-]","_").replace("..","_");if(safe.length()>80)safe=safe.substring(safe.length()-80);if(safe.isEmpty())safe="attachment";
    String token=java.util.UUID.randomUUID().toString();File f=new File(dir,token+"_"+safe);byte[] bytes=Base64.decode(data,Base64.DEFAULT);if(bytes.length>8*1024*1024)throw new IOException("too large");try(FileOutputStream o=new FileOutputStream(f)){o.write(bytes);}
    Uri uri=new Uri.Builder().scheme("content").authority(getPackageName()+".attachments").appendPath(f.getName()).build();
    Intent i=new Intent(Intent.ACTION_VIEW);i.setDataAndType(uri,mime);i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(i,"Open attachment"));
   }catch(Exception e){callback("error","没有可用的文件查看器 / No viewer available");}});
  }
  @JavascriptInterface public void bars(String color,boolean dark){runOnUiThread(()->{try{int c=Color.parseColor(color);getWindow().setStatusBarColor(c);getWindow().setNavigationBarColor(c);getWindow().getDecorView().setBackgroundColor(c);getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);}catch(Exception ignored){}});}
 }
 @Override protected void onActivityResult(int req,int res,Intent i){super.onActivityResult(req,res,i);
  if(req==FILE){if(chooser!=null){Uri[] files=null;if(res==RESULT_OK&&i!=null){ClipData clip=i.getClipData();if(clip!=null){files=new Uri[clip.getItemCount()];for(int j=0;j<files.length;j++)files[j]=clip.getItemAt(j).getUri();}else if(i.getData()!=null)files=new Uri[]{i.getData()};}chooser.onReceiveValue(files);chooser=null;}return;}
  if(req==IMPORT&&res==RESULT_OK&&i!=null){try{callback("import",new String(readLimited(getContentResolver().openInputStream(i.getData()),MAX),StandardCharsets.UTF_8));}catch(Exception e){callback("error","文件无法读取或过大 / Invalid or oversized file");}}
  if(req==EXPORT){String data=pendingExport;pendingExport=null;if(res==RESULT_OK&&i!=null&&data!=null){try(OutputStream out=getContentResolver().openOutputStream(i.getData())){out.write(data.getBytes(StandardCharsets.UTF_8));callback("exported","OK");}catch(Exception e){callback("error","导出失败 / Export failed");}}}
 }
 @Override protected void onPause(){
  if(web!=null)web.evaluateJavascript("window.flushEditors && window.flushEditors()",null);
  super.onPause();
 }
 @Override public void onBackPressed(){
  web.evaluateJavascript("window.appBack ? window.appBack() : false", handled -> {
   if (!"true".equals(handled) && !isFinishing()) finish();
  });
 }
 @Override protected void onDestroy(){web.removeJavascriptInterface("LifeNative");web.destroy();super.onDestroy();}
}
