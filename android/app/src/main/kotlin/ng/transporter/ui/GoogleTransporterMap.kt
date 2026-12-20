package ng.transporter.ui

import android.graphics.Color
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.JavascriptInterface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.viewinterop.AndroidView
import ng.transporter.app.BuildConfig
import ng.transporter.model.LatLng
import ng.transporter.model.PickupPoint
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "TransporterMap"

/**
 * Google Maps JavaScript renderer hosted in a hardened WebView. This uses the
 * browser Maps API key (not the native Android Maps SDK) and keeps map display
 * separate from Compose trip/search state.
 *
 * The page shows its own loading and error messages (a rejected key, a script
 * that never loads, a script error) instead of leaving a blank area, and every
 * console message is written to logcat under [TAG].
 */
@Composable
internal fun GoogleTransporterMap(
    points: List<PickupPoint>,
    modifier: Modifier = Modifier,
    selectedIds: Set<Long> = emptySet(),
    driver: LatLng? = null,
    center: LatLng? = null,
    routeOrigin: LatLng? = null,
    routeDestination: LatLng? = null,
    route: List<LatLng> = emptyList(),
    requestedOrigin: LatLng? = null,
    requestedDestination: LatLng? = null,
) {
    val context = LocalContext.current
    var pageReady by remember(context) { mutableStateOf(false) }
    var mapStatus by remember(context) { mutableStateOf("Google Maps loading") }
    val statusBridge = remember(context) {
        object {
            @JavascriptInterface fun onMapTilesLoaded() {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    mapStatus = "Google Maps tiles loaded"
                }
                Log.i(TAG, "Google Maps tiles loaded")
            }
            @JavascriptInterface fun onMapError(message: String) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    mapStatus = "Google Maps error: $message"
                }
                Log.e(TAG, "Google Maps error: $message")
            }
        }
    }
    val webView = remember(context, statusBridge) {
        WebView(context).apply {
            setBackgroundColor(Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.javaScriptCanOpenWindowsAutomatically = false
            webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(consoleMessage: ConsoleMessage): Boolean {
                    Log.i(
                        TAG,
                        "[${consoleMessage.messageLevel()}] ${consoleMessage.message()} " +
                            "(${consoleMessage.sourceId()}:${consoleMessage.lineNumber()})",
                    )
                    return true
                }
            }
        }
    }
    DisposableEffect(webView) {
        webView.addJavascriptInterface(statusBridge, "TransporterMapBridge")
        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String) {
                pageReady = true
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                val message = "Resource failed: ${request.url} (${error.errorCode}) ${error.description}"
                Log.w(TAG, message)
                mapStatus = "Google Maps resource error"
            }
        }
        webView.loadDataWithBaseURL(
            "https://appassets.androidplatform.net/",
            googleMapHtml(BuildConfig.GOOGLE_MAPS_API_KEY),
            "text/html",
            "UTF-8",
            null,
        )
        onDispose {
            pageReady = false
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
    }

    AndroidView(factory = { webView }, modifier = modifier.semantics { contentDescription = mapStatus })
    LaunchedEffect(pageReady, points, selectedIds, driver, center, routeOrigin, routeDestination, route, requestedOrigin, requestedDestination) {
        if (pageReady) {
            // The page keeps the payload until the Maps API has initialised, so
            // this is safe even when it runs before the script has loaded.
            webView.evaluateJavascript(
                "window.renderTransporterMap && window.renderTransporterMap(${mapPayload(points, selectedIds, driver, center, routeOrigin, routeDestination, route, requestedOrigin, requestedDestination)})",
                null,
            )
        }
    }
}

private fun mapPayload(
    points: List<PickupPoint>,
    selectedIds: Set<Long>,
    driver: LatLng?,
    center: LatLng?,
    origin: LatLng?,
    destination: LatLng?,
    route: List<LatLng>,
    requestedOrigin: LatLng?,
    requestedDestination: LatLng?,
): String {
    fun point(p: LatLng?): JSONObject? = p?.let { JSONObject().put("lat", it.lat).put("lng", it.lng) }
    return JSONObject()
        .put("points", JSONArray().apply {
            points.forEach { p ->
                put(JSONObject().put("id", p.id).put("lat", p.lat).put("lng", p.lng).put("selected", selectedIds.isEmpty() || p.id in selectedIds))
            }
        })
        .put("driver", point(driver) ?: JSONObject.NULL)
        .put("center", point(center) ?: JSONObject.NULL)
        .put("origin", point(origin) ?: JSONObject.NULL)
        .put("destination", point(destination) ?: JSONObject.NULL)
        .put("requestedOrigin", point(requestedOrigin) ?: JSONObject.NULL)
        .put("requestedDestination", point(requestedDestination) ?: JSONObject.NULL)
        .put("route", JSONArray().apply {
            route.forEach { put(JSONObject().put("lat", it.lat).put("lng", it.lng)) }
        })
        .toString()
}

private fun googleMapHtml(apiKey: String): String = """
<!doctype html>
<html>
<head>
  <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
  <meta name="referrer" content="strict-origin-when-cross-origin">
  <style>
    html,body{height:100%;width:100%;margin:0;padding:0;background:#f3f4f6;overflow:hidden}
    #map{height:100%;width:100%;position:absolute;left:0;top:0}
    #status{position:absolute;left:0;top:0;right:0;bottom:0;display:flex;align-items:center;justify-content:center;
      padding:24px;text-align:center;font:14px/1.45 sans-serif;color:#475569;background:#f3f4f6}
    #status.err{color:#b91c1c;background:#fef2f2}
    #status.hidden{display:none}
  </style>
</head>
<body>
<div id="map"></div>
<div id="status">Loading map…</div>
<script>
function transporterShowError(message) {
  var el = document.getElementById("status");
  el.className = "err";
  el.textContent = message;
}
// Google calls this when the API key is rejected (missing, invalid, restricted).
window.gm_authFailure = function() {
  transporterShowError("Google Maps rejected the API key. Check the key and its API restrictions.");
  if (window.TransporterMapBridge) window.TransporterMapBridge.onMapError("API key rejected; check Maps JavaScript API enablement, billing, and key restrictions");
};
window.onerror = function(message) {
  if (!window.__transporterMapReady) transporterShowError("Map error: " + message);
};
let markers = [];
let routeLine;
function initTransporterMap() {
  try {
    const map = new google.maps.Map(document.getElementById("map"), {
      center: {lat: 7.8023, lng: 6.7429},
      zoom: 12,
      mapTypeControl: false,
      streetViewControl: false,
      fullscreenControl: false,
      clickableIcons: false,
      gestureHandling: "greedy"
    });
    window.__transporterMap = map;
    window.__transporterMapReady = true;
    map.addListener("tilesloaded", function() {
      if (window.TransporterMapBridge) window.TransporterMapBridge.onMapTilesLoaded();
    });
    document.getElementById("status").className = "hidden";
    if (window.__transporterPayload) window.renderTransporterMap(window.__transporterPayload);
  } catch (e) {
    const message = e && e.message ? e.message : String(e);
    transporterShowError("Map error: " + message);
    if (window.TransporterMapBridge) window.TransporterMapBridge.onMapError(message);
  }
}
window.renderTransporterMap = function(data) {
  window.__transporterPayload = data;
  const map = window.__transporterMap;
  if (!map) return;
  markers.forEach(marker => marker.setMap(null));
  markers = [];
  if (routeLine) routeLine.setMap(null);
  const bounds = new google.maps.LatLngBounds();
  let hasBounds = false;
  const addMarker = (point, title, color, scale) => {
    if (!point) return;
    const marker = new google.maps.Marker({
      map,
      position: point,
      title,
      icon: {
        path: google.maps.SymbolPath.CIRCLE,
        scale,
        fillColor: color,
        fillOpacity: 1,
        strokeColor: "#ffffff",
        strokeWeight: 2
      }
    });
    markers.push(marker);
    bounds.extend(point);
    hasBounds = true;
  };
  (data.points || []).forEach(p => addMarker({lat:p.lat,lng:p.lng}, p.selected ? "Pickup point" : "Stop", p.selected ? "#16a34a" : "#94a3b8", p.selected ? 7 : 5));
  addMarker(data.driver, "Driver", "#2563eb", 8);
  addMarker(data.origin, "Pickup point", "#16a34a", 9);
  addMarker(data.destination, "Drop-off point", "#dc2626", 9);
  addMarker(data.requestedOrigin, "Your requested starting point", "#64748b", 5);
  addMarker(data.requestedDestination, "Your requested destination", "#64748b", 5);
  const path = (data.route || []).map(p => ({lat:p.lat,lng:p.lng}));
  if (path.length < 2 && data.origin && data.destination) path.push(data.origin, data.destination);
  if (path.length >= 2) {
    routeLine = new google.maps.Polyline({
      map,
      path,
      geodesic: false,
      strokeColor: "#2563eb",
      strokeOpacity: 0.38,
      strokeWeight: 5
    });
    path.forEach(p => { bounds.extend(p); hasBounds = true; });
  }
  if (hasBounds) map.fitBounds(bounds, 64);
  else if (data.center) { map.setCenter(data.center); map.setZoom(12.5); }
};
setTimeout(function() {
  if (!window.__transporterMapReady && document.getElementById("status").className !== "err") {
    transporterShowError("Google Maps didn't finish loading. Check your connection and try again.");
  }
}, 12000);
</script>
<script async defer src="https://maps.googleapis.com/maps/api/js?key=${apiKey}&callback=initTransporterMap" onerror="transporterShowError('Could not load Google Maps. Check your connection and try again.')"></script>
</body>
</html>
""".trimIndent()
