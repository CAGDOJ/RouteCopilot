package com.routecopilot.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import com.routecopilot.data.GeoPoint
import com.routecopilot.data.RouteStop
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import android.util.LruCache
import kotlin.math.*

internal object MapProjection {
    fun x(lon: Double): Double = (lon + 180.0) / 360.0
    fun y(lat: Double): Double {
        val r = Math.toRadians(lat.coerceIn(-85.05112878, 85.05112878))
        return (1.0 - ln(tan(r) + 1.0 / cos(r)) / Math.PI) / 2.0
    }
}

private data class Pin(val number: Int, val point: GeoPoint, val occurrence: Boolean)
private data class Tile(val z: Int, val x: Int, val y: Int)

@Composable
fun RouteMapView(
    stops: List<RouteStop>,
    coordinates: Map<String, GeoPoint>,
    modifier: Modifier = Modifier,
    interactive: Boolean = false
) {
    val pins = remember(stops, coordinates) {
        stops.mapNotNull { stop ->
            val point = stop.coordinate ?: coordinates[stop.id] ?: return@mapNotNull null
            if (!point.latitude.isFinite() || !point.longitude.isFinite()) return@mapNotNull null
            Pin(stop.stopNumber, point, stop.hasOccurrence)
        }
    }
    AndroidView(modifier = modifier, factory = { NativeRouteMap(it) }, update = { view ->
        view.interactive = interactive
        view.setPins(pins, stops.isEmpty())
    })
}

// Native drawing: numbered points are rendered immediately, even offline.
// Online tiles are optional and never determine whether route points are visible.
private class NativeRouteMap(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var pins = emptyList<Pin>()
    private var noStops = true
    private var centerX = .5
    private var centerY = .5
    private var zoom = 13
    private var lastX = 0f
    private var lastY = 0f
    private var scaleAccumulator = 1f
    private var active = false
    var interactive = false
    private val requested = mutableSetOf<Tile>()
    private val tiles = mutableMapOf<Tile, Bitmap>()
    private val detector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(d: ScaleGestureDetector): Boolean { scaleAccumulator = 1f; return true }
        override fun onScale(d: ScaleGestureDetector): Boolean {
            scaleAccumulator *= d.scaleFactor
            if (scaleAccumulator > 1.55f && zoom < 19) { zoom++; scaleAccumulator = 1f; invalidate() }
            else if (scaleAccumulator < .65f && zoom > 2) { zoom--; scaleAccumulator = 1f; invalidate() }
            return true
        }
        override fun onScaleEnd(d: ScaleGestureDetector) { requestVisible() }
    })

    fun setPins(newPins: List<Pin>, empty: Boolean) {
        if (pins == newPins && noStops == empty) return
        pins = newPins; noStops = empty
        fit(); invalidate(); requestVisible()
    }

    private fun tileSize(): Double = 256.0 * density
    private fun world(): Double = tileSize() * (1 shl zoom)
    private fun left(): Double = centerX * world() - width / 2.0
    private fun top(): Double = centerY * world() - height / 2.0
    private fun px(x: Double): Float = (x * world() - left()).toFloat()
    private fun py(y: Double): Float = (y * world() - top()).toFloat()

    private fun fit() {
        if (pins.isEmpty() || width <= 0 || height <= 0) return
        val xs = pins.map { MapProjection.x(it.point.longitude) }
        val ys = pins.map { MapProjection.y(it.point.latitude) }
        centerX = (xs.min() + xs.max()) / 2
        centerY = (ys.min() + ys.max()) / 2
        val spanX = (xs.max() - xs.min()).coerceAtLeast(.0000001)
        val spanY = (ys.max() - ys.min()).coerceAtLeast(.0000001)
        val availableX = (width - 56*density).coerceAtLeast(40*density)
        val availableY = (height - 68*density).coerceAtLeast(40*density)
        zoom = floor(log2(min(availableX/spanX, availableY/spanY) / tileSize())).toInt().coerceIn(2, 17)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        fit(); requestVisible()
    }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); active = true; requestVisible() }
    override fun onDetachedFromWindow() { active = false; requested.clear(); tiles.clear(); super.onDetachedFromWindow() }

    private fun visibleTiles(): List<Tile> {
        if (width <= 0 || height <= 0 || pins.isEmpty()) return emptyList()
        val n = 1 shl zoom
        val size = tileSize()
        val x0 = floor(left()/size).toInt().coerceIn(0,n-1)
        val x1 = floor((left()+width-1)/size).toInt().coerceIn(0,n-1)
        val y0 = floor(top()/size).toInt().coerceIn(0,n-1)
        val y1 = floor((top()+height-1)/size).toInt().coerceIn(0,n-1)
        return (x0..x1).flatMap { x -> (y0..y1).map { y -> Tile(zoom,x,y) } }.take(36)
    }

    private fun requestVisible() {
        if (!active) return
        val visible = visibleTiles()
        tiles.keys.retainAll(visible.toSet())
        visible.forEach { tile ->
            if (tiles.containsKey(tile) || !requested.add(tile)) return@forEach
            TileSource.fetch(context.applicationContext, tile) { image ->
                post {
                    requested.remove(tile)
                    if (active && image != null && tile in visibleTiles()) {
                        tiles[tile] = image
                        invalidate()
                    }
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(233,239,245))
        if (pins.isEmpty()) {
            paint.color = Color.rgb(82,98,119); paint.textSize = 13*density; paint.textAlign = Paint.Align.CENTER
            canvas.drawText(if (noStops) "Nenhuma parada pendente" else "Sem coordenadas no arquivo",width/2f,height/2f,paint)
            return
        }
        var count = 0
        val visible = visibleTiles()
        visible.forEach { tile ->
            val bitmap = tiles[tile] ?: return@forEach
            val l = (tile.x * tileSize() - left()).toFloat()
            val t = (tile.y * tileSize() - top()).toFloat()
            val sz = tileSize().toFloat()
            paint.alpha = 255
            canvas.drawBitmap(bitmap,null,RectF(l,t,l+sz,t+sz),paint)
            count++
        }
        val points = pins.map { px(MapProjection.x(it.point.longitude)) to py(MapProjection.y(it.point.latitude)) }
        if (points.size > 1) {
            val path = Path()
            points.forEachIndexed { i,p -> if(i==0) path.moveTo(p.first,p.second) else path.lineTo(p.first,p.second) }
            paint.style = Paint.Style.STROKE; paint.strokeWidth = 2*density
            paint.color = Color.rgb(37,99,235); paint.alpha = 165
            paint.pathEffect = android.graphics.DashPathEffect(floatArrayOf(5*density,4*density),0f)
            canvas.drawPath(path,paint); paint.pathEffect = null; paint.style = Paint.Style.FILL; paint.alpha = 255
        }
        paint.textAlign = Paint.Align.CENTER; paint.typeface = Typeface.DEFAULT_BOLD
        val radius = if (pins.size > 40 && !interactive) 8*density else 12*density
        points.forEachIndexed { i,p ->
            paint.color = Color.WHITE; canvas.drawCircle(p.first,p.second,radius+1.3f*density,paint)
            paint.color = if(pins[i].occurrence) Color.rgb(220,91,8) else Color.rgb(20,89,219)
            canvas.drawCircle(p.first,p.second,radius,paint)
            paint.color = Color.WHITE; paint.textSize = if(radius < 10*density) 8*density else 11*density
            canvas.drawText(pins[i].number.toString(),p.first,p.second-(paint.ascent()+paint.descent())/2,paint)
        }
        paint.typeface = Typeface.DEFAULT
        paint.textAlign = Paint.Align.LEFT; paint.textSize = 10*density
        val label = if(count == 0) "Esquema das paradas • sem ruas" else if(count < visible.size) "Mapa parcial • © OpenStreetMap" else "© OpenStreetMap contributors"
        paint.color = Color.WHITE; canvas.drawRect(0f,height-20*density,width.toFloat(),height.toFloat(),paint)
        paint.color = Color.rgb(23,36,61); canvas.drawText(label,6*density,height-6*density,paint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive || pins.isEmpty()) return false
        detector.onTouchEvent(event)
        when(event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); lastX=event.x;lastY=event.y }
            MotionEvent.ACTION_MOVE -> {
                if(!detector.isInProgress && event.pointerCount==1) {
                    centerX = (centerX-(event.x-lastX)/world()).coerceIn(0.0,1.0)
                    centerY = (centerY-(event.y-lastY)/world()).coerceIn(0.0,1.0)
                    invalidate()
                }
                lastX=event.x;lastY=event.y
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val index=if(event.actionIndex==0) 1 else 0
                if(index < event.pointerCount){lastX=event.getX(index);lastY=event.getY(index)}
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false); requestVisible(); performClick()
            }
        }
        return true
    }
    override fun performClick(): Boolean { super.performClick(); return true }
}

// Pilot street tiles: fetch only currently visible tiles; cached on disk for at least seven days.
// Configure a suitable tile provider before commercial rollout.
private object TileSource {
    private val executor = Executors.newFixedThreadPool(2)
    private val cache = object : LruCache<Tile,Bitmap>(12*1024*1024) {
        override fun sizeOf(key: Tile, value: Bitmap): Int = value.byteCount
    }
    private const val WEEK = 7L*24*60*60*1000
    fun fetch(context: Context, tile: Tile, callback: (Bitmap?) -> Unit) {
        cache.get(tile)?.let { callback(it); return }
        executor.execute {
            val image = runCatching {
                val dir = File(context.cacheDir,"rc_street_tiles").apply { mkdirs() }
                val file = File(dir,""+tile.z+"_"+tile.x+"_"+tile.y+".png")
                val disk = if(file.isFile && System.currentTimeMillis()-file.lastModified() < WEEK) BitmapFactory.decodeFile(file.path) else null
                disk ?: run {
                    val con = URL("https://tile.openstreetmap.org/"+tile.z+"/"+tile.x+"/"+tile.y+".png").openConnection() as HttpURLConnection
                    try {
                        con.connectTimeout=4000;con.readTimeout=4000
                        con.setRequestProperty("User-Agent","RouteCopilot Android pilot (https://github.com/CAGDOJ/RouteCopilot)")
                        if(con.responseCode != 200) null else {
                            val bytes = con.inputStream.use { it.readBytes() }
                            val bmp = BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                            if(bmp != null) {
                                file.writeBytes(bytes)
                                val files=dir.listFiles().orEmpty().sortedBy { it.lastModified() }
                                var size=files.sumOf { it.length() }
                                for(old in files) { if(size<=32L*1024*1024) break; val length=old.length(); if(old.delete()) size-=length }
                            }
                            bmp
                        }
                    } finally { con.disconnect() }
                }
            }.getOrNull()
            if(image!=null) cache.put(tile,image)
            callback(image)
        }
    }
}
