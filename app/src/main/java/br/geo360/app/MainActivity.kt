package br.geo360.app

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var web: WebView

    // Deixe true na primeira vez: se o app não achar o ponto, ele mostra
    // na tela o texto que viu, para eu ajustar o script. Depois pode ser false.
    private val DEBUG = true

    private val START =
        "https://portal-goiania.geo360.com.br/icad/map/-49.27212747925044,-16.71534896439897,17/list"

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 1)

        web = WebView(this)
        setContentView(web)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.setGeolocationEnabled(true)
        web.addJavascriptInterface(Bridge(), "Android")

        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(
                origin: String, callback: GeolocationPermissions.Callback
            ) {
                callback.invoke(origin, true, false)
            }
        }

        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val uri = request.url
                val host = uri.host ?: ""
                // Links do próprio Geo360 ficam dentro do app; o resto (Maps, Waze, geo:) abre fora
                if (host.endsWith("geo360.com.br")) return false
                openExternal(uri)
                return true
            }

            override fun onPageFinished(view: WebView, url: String) {
                view.evaluateJavascript("window.__DEBUG=" + DEBUG + ";" + INJECT, null)
            }
        }
        web.loadUrl(START)
    }

    inner class Bridge {
        @JavascriptInterface
        fun openMaps(lat: String, lon: String) {
            runOnUiThread { openExternal(Uri.parse("geo:" + lat + "," + lon + "?q=" + lat + "," + lon)) }
        }

        @JavascriptInterface
        fun debug(msg: String) {
            runOnUiThread { Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show() }
        }
    }

    private fun openExternal(uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW, uri)
        if (uri.scheme == "geo") intent.setPackage("com.google.android.apps.maps")
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (_: ActivityNotFoundException) {
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    companion object {
        // JavaScript injetado no site. Detecta o clique, procura coordenadas
        // (em links de Maps/Waze ou no texto do balão/painel) e chama o Maps.
        private val INJECT = """
(function () {
  if (window.__g360) return;
  window.__g360 = true;

  var COORD = /(-?\d{1,2}\.\d{4,})\s*[,;]?\s*(-?\d{1,3}\.\d{4,})/;
  var lastOpen = 0;

  function fix(a, b) {
    a = parseFloat(a); b = parseFloat(b);
    if (Math.abs(a) > Math.abs(b)) { var t = a; a = b; b = t; } // Goiânia: lat ~16, lon ~49
    return [a, b];
  }

  function fromHref(h) {
    var m = h.match(/[?&](?:destination|q|daddr|ll)=(-?\d+\.\d+)(?:,|%2C)(-?\d+\.\d+)/i)
         || h.match(/@(-?\d+\.\d+),(-?\d+\.\d+)/)
         || h.match(/geo:(-?\d+\.\d+),(-?\d+\.\d+)/)
         || h.match(/[?&]ll=(-?\d+\.\d+),(-?\d+\.\d+)/);
    return m ? fix(m[1], m[2]) : null;
  }

  function panels() {
    return document.querySelectorAll(
      '[class*=popup],[class*=Popup],[class*=panel],[class*=Panel],' +
      '[class*=drawer],[class*=Drawer],[class*=modal],[class*=Modal],' +
      '[class*=card],[class*=Card],[class*=info],[class*=Info],[role=dialog]');
  }

  function scan() {
    var links = document.querySelectorAll('a[href]');
    for (var i = 0; i < links.length; i++) {
      var h = links[i].href || '';
      if (/maps|waze|geo:/i.test(h)) { var c = fromHref(h); if (c) return c; }
    }
    var ps = panels();
    for (var j = 0; j < ps.length; j++) {
      var m = (ps[j].innerText || '').match(COORD);
      if (m) return fix(m[1], m[2]);
    }
    return null;
  }

  document.addEventListener('click', function () {
    var stamp = Date.now();
    window.__lastClick = stamp;
    [500, 1200, 2500].forEach(function (delay, idx) {
      setTimeout(function () {
        if (window.__lastClick !== stamp || window.__done === stamp) return;
        var c = scan();
        if (c) {
          window.__done = stamp;
          if (Date.now() - lastOpen > 3000) {
            lastOpen = Date.now();
            Android.openMaps(String(c[0]), String(c[1]));
          }
        } else if (idx === 2 && window.__DEBUG) {
          var txt = '';
          var ps = panels();
          for (var k = 0; k < ps.length && txt.length < 300; k++) {
            var t = (ps[k].innerText || '').replace(/\s+/g, ' ').trim();
            if (t) txt += '[' + t.slice(0, 100) + '] ';
          }
          Android.debug(txt ? 'Nao achei coordenadas. Vi: ' + txt : 'Nao achei nenhum painel/balao.');
        }
      }, delay);
    });
  }, true);
})();
"""
    }
}
