package com.routecopilot.map

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.routecopilot.data.GeoPoint
import com.routecopilot.data.PackageStatus
import com.routecopilot.data.RouteStop
import org.json.JSONArray
import org.json.JSONObject

private val MapBackground = Color(0xFFF0F4F8)
private val MapMuted = Color(0xFF94A3B8)

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RouteMapView(
    stops: List<RouteStop>,
    coordinates: Map<String, GeoPoint>,
    modifier: Modifier = Modifier
) {
    val mapped = stops.mapNotNull { stop ->
        val point = stop.coordinate ?: coordinates[stop.id] ?: return@mapNotNull null
        stop to point
    }

    if (mapped.isEmpty()) {
        Box(
            modifier = modifier.background(MapBackground),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (stops.isEmpty()) "Nenhuma parada pendente" else "Sem coordenadas. Sincronize novamente o romaneio SPX.",
                color = MapMuted,
                fontSize = 12.sp
            )
        }
        return
    }

    val markersJson = JSONArray().apply {
        mapped.forEach { (stop, point) ->
            val occurrence = stop.hasOccurrence
            put(JSONObject().apply {
                put("n", stop.stopNumber)
                put("lat", point.latitude)
                put("lon", point.longitude)
                put("occurrence", occurrence)
                put("count", stop.activePackages.size)
            })
        }
    }.toString()

    AndroidView(
        modifier = modifier,
        factory = { context ->
            WebView(context).apply {
                setBackgroundColor(AndroidColor.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
            }
        },
        update = { webView ->
            if (webView.tag != markersJson) {
                webView.tag = markersJson
                webView.loadDataWithBaseURL(
                    "https://routecopilot.local/",
                    mapHtml(markersJson),
                    "text/html",
                    "UTF-8",
                    null
                )
            }
        }
    )
}

private fun mapHtml(markersJson: String): String = """
<!doctype html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=yes">
<link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
<style>
html,body,#map{height:100%;width:100%;margin:0;background:#e9eff5;overflow:hidden}
.leaflet-container{font-family:system-ui,-apple-system,sans-serif;background:#e9eff5}
.stop-marker{width:30px;height:30px;border-radius:50%;display:flex;align-items:center;justify-content:center;color:#fff;font-weight:800;font-size:12px;border:3px solid #fff;box-shadow:0 2px 8px rgba(0,0,0,.35)}
.normal{background:#2563eb}.occurrence{background:#f97316}
.leaflet-popup-content-wrapper,.leaflet-popup-tip{background:#111c2e;color:#f8fafc}
</style>
</head>
<body>
<div id="map"></div>
<svg id="fallback" viewBox="0 0 360 260" preserveAspectRatio="xMidYMid meet" style="position:absolute;inset:0;width:100%;height:100%;background:#e9eff5" aria-label="Esquema das paradas, sem ruas"></svg>
<div id="notice" style="position:absolute;bottom:20px;left:8px;z-index:1000;background:white;color:#142237;padding:5px;border-radius:5px;font:11px system-ui">Sequência indicativa</div>
<script>
const items=$markersJson;
const sketch=document.getElementById('fallback'), ns='http://www.w3.org/2000/svg';
const lat=items.map(p=>p.lat), lon=items.map(p=>p.lon);
const loX=Math.min(...lon), hiX=Math.max(...lon), loY=Math.min(...lat), hiY=Math.max(...lat);
const sx=hiX-loX, sy=hiY-loY, scale=Math.min(310/Math.max(sx,0.000001),210/Math.max(sy,0.000001));
const pts=items.map(p=>[180+(p.lon-(hiX+loX)/2)*scale,130-(p.lat-(hiY+loY)/2)*scale]);
function add(tag,attrs,label){const e=document.createElementNS(ns,tag);Object.keys(attrs).forEach(k=>e.setAttribute(k,attrs[k]));if(label)e.textContent=label;sketch.appendChild(e);}
add('polyline',{points:pts.map(p=>p.join(',')).join(' '),fill:'none',stroke:'#2563eb','stroke-width':2,'stroke-dasharray':'4 3'});
pts.forEach((p,i)=>{add('circle',{cx:p[0],cy:p[1],r:8,fill:items[i].occurrence?'#ed6508':'#1459db',stroke:'white','stroke-width':1});add('text',{x:p[0],y:p[1]+3,'text-anchor':'middle',fill:'white','font-size':8},String(items[i].n));});
document.getElementById('notice').textContent='Esquema das paradas • sem ruas';
</script>
<script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
<script>
if (typeof L === 'undefined') { document.getElementById('notice').textContent='Sem ruas • esquema das paradas'; throw new Error('Leaflet indisponível'); }
const map=L.map('map',{zoomControl:true,attributionControl:true});
const tiles=L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',{maxZoom:19,attribution:'© OpenStreetMap'});
tiles.on('tileload',()=>{sketch.style.display='none';document.getElementById('notice').textContent='Sequência indicativa';});
tiles.addTo(map);
const points=[];
items.forEach(item=>{
  const cls=item.occurrence?'occurrence':'normal';
  const icon=L.divIcon({className:'',html:`<div class="stop-marker ${'$'}{cls}">${'$'}{item.n}</div>`,iconSize:[30,30],iconAnchor:[15,15]});
  L.marker([item.lat,item.lon],{icon}).addTo(map)
    .bindPopup(`<b>Parada ${'$'}{item.n}</b><br>${'$'}{item.count} pedido(s)`);
  points.push([item.lat,item.lon]);
});
if(points.length===1){map.setView(points[0],16);} else {map.fitBounds(points,{padding:[22,22]});}
if(points.length>1){L.polyline(points,{color:'#f97316',weight:4,opacity:.8,dashArray:'6 5'}).addTo(map);}
</script>
</body>
</html>
""".trimIndent()
