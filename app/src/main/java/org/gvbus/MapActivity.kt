package org.gvbus

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject

class MapActivity : AppCompatActivity() {

    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()

        val rawJson = assets.open("OpenStreetMap.json").bufferedReader().use { it.readText() }
        val tileUrl = JSONObject(rawJson).getString("tile_url").replace(" ", "")

        val lat = intent.getDoubleExtra("lat", -20.3297)
        val lon = intent.getDoubleExtra("lon", -40.2925)
        val zoom = intent.getIntExtra("zoom", 15)

        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.userAgentString = UserAgent.get(this@MapActivity)
            webChromeClient = WebChromeClient()
            loadDataWithBaseURL(
                "https://localhost/",
                buildMapHtml(tileUrl, lat, lon, zoom),
                "text/html",
                "UTF-8",
                null
            )
        }

        setContentView(webView)
    }

    private fun buildMapHtml(tileUrl: String, lat: Double, lon: Double, zoom: Int): String {
        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
            <style>
              html, body, canvas { margin:0; padding:0; width:100%; height:100%; overflow:hidden; background:#e5e3df; touch-action:none; }
            </style>
            </head>
            <body>
            <canvas id="c"></canvas>
            <script>
            const TILE_URL = "$tileUrl";
            const canvas = document.getElementById('c');
            const ctx = canvas.getContext('2d');
            let W = 0, H = 0, dpr = window.devicePixelRatio || 1;
            let centerLat = $lat, centerLon = $lon, zoom = $zoom;
            const tileCache = {};

            function resize() {
              W = window.innerWidth; H = window.innerHeight;
              canvas.width = W * dpr; canvas.height = H * dpr;
              ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
              draw();
            }
            window.addEventListener('resize', resize);

            function lon2x(lon, z) { return (lon + 180) / 360 * Math.pow(2, z); }
            function lat2y(lat, z) {
              const rad = lat * Math.PI / 180;
              return (1 - Math.log(Math.tan(rad) + 1 / Math.cos(rad)) / Math.PI) / 2 * Math.pow(2, z);
            }
            function x2lon(x, z) { return x / Math.pow(2, z) * 360 - 180; }
            function y2lat(y, z) {
              const n = Math.PI - 2 * Math.PI * y / Math.pow(2, z);
              return 180 / Math.PI * Math.atan(0.5 * (Math.exp(n) - Math.exp(-n)));
            }

            function getTile(z, x, y) {
              const maxT = Math.pow(2, z);
              if (y < 0 || y >= maxT) return null;
              const wx = ((x % maxT) + maxT) % maxT;
              const key = z + '/' + wx + '/' + y;
              if (!tileCache[key]) {
                const img = new Image();
                img.crossOrigin = 'anonymous';
                img.onload = () => draw();
                img.src = TILE_URL.replace('{z}', z).replace('{x}', wx).replace('{y}', y);
                tileCache[key] = img;
              }
              return tileCache[key];
            }

            function draw() {
              ctx.clearRect(0, 0, W, H);
              const cx = lon2x(centerLon, zoom);
              const cy = lat2y(centerLat, zoom);
              const ts = 256;
              for (let tx = Math.floor(cx - W / (2 * ts)); tx <= Math.floor(cx + W / (2 * ts)); tx++) {
                for (let ty = Math.floor(cy - H / (2 * ts)); ty <= Math.floor(cy + H / (2 * ts)); ty++) {
                  const sx = W / 2 + (tx - cx) * ts;
                  const sy = H / 2 + (ty - cy) * ts;
                  const img = getTile(zoom, tx, ty);
                  if (img && img.complete && img.naturalWidth > 0) {
                    ctx.drawImage(img, sx, sy, ts, ts);
                  } else {
                    ctx.fillStyle = '#eceae4';
                    ctx.fillRect(sx, sy, ts, ts);
                  }
                }
              }
            }

            let dragging = false, lastX = 0, lastY = 0, lastDist = 0;
            canvas.addEventListener('pointerdown', e => {
              dragging = true; lastX = e.clientX; lastY = e.clientY;
            });
            canvas.addEventListener('pointermove', e => {
              if (!dragging) return;
              const dx = e.clientX - lastX;
              const dy = e.clientY - lastY;
              lastX = e.clientX; lastY = e.clientY;
              centerLon = x2lon(lon2x(centerLon, zoom) - dx / 256, zoom);
              centerLat = y2lat(lat2y(centerLat, zoom) - dy / 256, zoom);
              draw();
            });
            canvas.addEventListener('pointerup', () => { dragging = false; });

            canvas.addEventListener('touchmove', e => {
              if (e.touches.length === 2) {
                dragging = false;
                const d = Math.hypot(
                  e.touches[0].clientX - e.touches[1].clientX,
                  e.touches[0].clientY - e.touches[1].clientY
                );
                if (lastDist > 0 && Math.abs(d - lastDist) > 25) {
                  zoom = Math.max(11, Math.min(18, zoom + (d > lastDist ? 1 : -1)));
                  lastDist = d;
                  draw();
                } else if (lastDist === 0) {
                  lastDist = d;
                }
              }
            });
            canvas.addEventListener('touchend', () => { lastDist = 0; });

            resize();
            </script>
            </body>
            </html>
        """.trimIndent()
    }

    override fun onDestroy() {
        super.onDestroy()
        webView.destroy()
    }
}