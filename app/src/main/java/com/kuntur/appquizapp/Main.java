package com.kuntur.appquizapp;
import android.app.Activity;import android.os.Bundle;import android.webkit.*;
public class Main extends Activity{WebView w;
@Override protected void onCreate(Bundle b){super.onCreate(b);w=new WebView(this);WebSettings s=w.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);w.setWebChromeClient(new WebChromeClient());setContentView(w);w.loadUrl("file:///android_asset/index.html");}
@Override public void onBackPressed(){if(w.canGoBack())w.goBack();else super.onBackPressed();}}
