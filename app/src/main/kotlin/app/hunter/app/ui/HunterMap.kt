package app.hunter.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.view.Gravity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.hunter.app.fuel.PriceSource
import app.hunter.app.fuel.ResolvedFuelStation
import app.hunter.app.nearby.ENCOUNTER_ICON
import app.hunter.app.nearby.OWN_ICON_SEARCHING
import app.hunter.app.nearby.PROPOSAL_ICON
import app.hunter.app.nearby.PROPOSAL_ICON_COMBINA
import app.hunter.app.nearby.BonecoFeature
import app.hunter.app.nearby.DURACAO_BONECO_MS
import app.hunter.app.nearby.bonecoFeatures
import app.hunter.app.nearby.chaveDaSeta
import app.hunter.app.nearby.chaveDoIcone
import app.hunter.app.nearby.ownMarkerIcon
import app.hunter.app.nearby.precisaAnimar
import app.hunter.app.nearby.quadroDosBonecos
import app.hunter.app.nearby.toProposalFeature
import app.hunter.nearby.Participante
import app.hunter.nearby.Ponto
import app.hunter.nearby.Proposta
import app.hunter.nearby.Veiculo
import app.hunter.nearby.Vizinho
import app.hunter.model.GeoBox
import app.hunter.model.TrackPoint
import app.hunter.nav.LatLon
import java.util.Locale
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconPitchAlignment
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconSize
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineOpacity
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.textAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.textAnchor
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textField
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.textOffset
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

/** Marcador de um amigo na estrada exibido no mapa. */
data class FriendMarker(
    val uid: String,
    val name: String,
    val lat: Double,
    val lon: Double,
    val bearing: Float? = null,
    val timeAgoText: String = "",
    val carro: Boolean = false,
)

/**
 * Formata o tempo decorrido desde a última atualização de localização de um amigo.
 * Retorna null se expirado (> 5 minutos), "agora" se < 30s, "há 1 min", "há 3 min", etc.
 */
fun formatFriendElapsed(updatedAtMs: Long, nowMs: Long = System.currentTimeMillis()): String? {
    val diff = nowMs - updatedAtMs
    if (diff > 5 * 60_000L) return null
    if (diff < 30_000L) return "agora"
    val minutes = maxOf(1L, diff / 60_000L)
    return "há $minutes min"
}

/** Como a câmera se comporta. */
sealed interface MapCamera {
    /** O usuário mexe livremente. */
    data object Free : MapCamera

    /** Segue a posição; [rotate] gira o mapa com o rumo (modo navegação), [tilt] inclina. */
    data class Follow(
        val zoom: Double = 16.0,
        val tilt: Double = 0.0,
        val rotate: Boolean = false,
        /** Zoom que varia com a velocidade (modo navegação); [zoom] vira só o ponto de partida. */
        val adaptive: Boolean = false,
    ) : MapCamera

    /** Enquadra todos os [points] (pré-visualização de rota, detalhe de viagem). */
    data class Fit(val points: List<LatLon>) : MapCamera

    /** Foca em coordenadas específicas (ex.: amigo no mapa). */
    data class Target(val lat: Double, val lon: Double, val zoom: Double = 16.0) : MapCamera
}

// "positron" é bem mais leve que o "liberty" (sem prédios 3D nem centenas de ícones): rola sem travar.
internal const val STYLE_LIGHT = "https://tiles.openfreemap.org/styles/positron"
internal const val STYLE_DARK = "https://tiles.openfreemap.org/styles/dark"
private const val REASON_API_GESTURE = 1

private const val SRC_ALT = "alt-src"
private const val SRC_ROUTE = "route-src"
private const val SRC_TRAIL = "trail-src"
private const val SRC_DEST = "dest-src"
private const val SRC_FRIENDS = "friends-src"
private const val SRC_ME = "me-src"
private const val SRC_FUEL = "fuel-src"
private const val SRC_NEARBY = "nearby-src"
private const val LAYER_BONECOS = "nearby-bonecos"
private const val LAYER_SETAS = "nearby-setas"
private const val SRC_PROPOSALS = "nearby-proposals-src"
private const val SRC_FUEL_STATE = "fuel-state-src"
private const val SRC_FUEL_CITY = "fuel-city-src"
private const val SRC_PERIGOS = "perigos-src"
private const val SRC_LUGARES = "lugares-src"
private const val LAYER_LUGARES = "lugares-symbol"
private const val SRC_AVISOS = "avisos-src"
private const val LAYER_AVISOS = "avisos-symbol"

/** Avisos da comunidade aparecem a partir deste zoom (são poucos; abaixo disso ficam pequenos demais para tocar). */
private const val AVISO_MIN_ZOOM = 8f

/** Radares, lombadas e travessias só aparecem a partir deste zoom (abaixo, são pontos demais). */
private const val PERIGO_MIN_ZOOM = 13f

/** Abaixo deste zoom o mapa mostra a média do estado; entre este e [STATION_MIN_ZOOM], a do município. */
private const val CITY_MIN_ZOOM = 6.5f

/** Abaixo deste zoom aparece a média do estado; a partir dele, os postos com preço próprio. */
private const val STATION_MIN_ZOOM = 9f

/**
 * Mapa (MapLibre + OpenFreeMap, sem chave de API). Desenha: rota principal, rotas alternativas, trilha
 * gravada colorida por velocidade, destino, amigos na estrada, postos de combustível e a posição do motociclista.
 * Tudo é redesenhado quando os parâmetros mudam; a câmera obedece a [camera].
 */
@Composable
fun HunterMap(
    modifier: Modifier = Modifier,
    dark: Boolean = LocalDark.current,
    me: TrackPoint? = null,
    friends: List<FriendMarker> = emptyList(),
    /** Bonecos de quem está por perto, moto e carro (só posição aproximada, rumo e tipo de veículo). */
    bonecos: List<Vizinho> = emptyList(),
    /** Sessão da própria pessoa no encontro: nunca vira boneco. */
    minhaSessao: String? = null,
    /** Propostas abertas por perto: um ponto com "N de M" (ocupadas de total) em cada. */
    proposals: List<Proposta> = emptyList(),
    /** Ponto do encontro em que o usuário está (nulo fora de um). */
    encounterPoint: Ponto? = null,
    /** "Ponto escolhido" até a proposta valer; "Ponto do encontro" depois. */
    encounterPointLabel: String = "Ponto do encontro",
    /** Participantes do encontro com posição (bonecos do mesmo tipo de quem olha); a própria sessão é filtrada aqui. */
    encounterRiders: List<Participante> = emptyList(),
    /** Procurando rolê: o próprio marcador vira a moto laranja ("rider-self"). */
    nearbySearching: Boolean = false,
    fuelStations: List<ResolvedFuelStation> = emptyList(),
    /** Radares, lombadas e travessias (já filtrados pelas categorias ligadas); a lista só muda quando os quadrados carregam. */
    perigos: List<app.hunter.nav.perigos.PerigoPonto> = emptyList(),
    /** Sugestões de lugares do rolê aberto (vazia fora dele): um pino por tipo, sem texto. */
    lugares: List<app.hunter.nav.lugares.LugarComDistancia> = emptyList(),
    /** Id do lugar escolhido (o mesmo cartão da lista): o pino aparece maior. */
    lugarSelecionadoId: String? = null,
    /** Avisos da comunidade (blitz, acidente...): camada própria, um pino por tipo; anel cinza quando antigos. */
    avisos: List<app.hunter.nav.avisos.AvisoComunitario> = emptyList(),
    /** Relógio (ms) para decidir o anel de "antigo"; a tela o avança de minuto em minuto. */
    avisosAgoraMs: Long = 0L,
    /** A última busca falhou: todos os pinos aparecem como antigos. */
    avisosDesatualizados: Boolean = false,
    stateAverages: List<app.hunter.app.fuel.StateAverage> = emptyList(),
    cityAverages: List<app.hunter.app.fuel.CityAverage> = emptyList(),
    /** Modelo de endereço das imagens de trânsito (null = sem camada) e se ela está ligada. */
    trafficTileUrl: String? = null,
    showTraffic: Boolean = false,
    route: List<LatLon>? = null,
    altRoutes: List<List<LatLon>> = emptyList(),
    trail: List<TrackPoint>? = null,
    destination: LatLon? = null,
    /** Progresso da navegação (só durante a navegação): permite desenhar o marcador sobre o traçado. */
    navProgress: app.hunter.nav.NavProgress? = null,
    camera: MapCamera = MapCamera.Free,
    /** Muda para reaplicar a câmera (ex.: botão "centralizar"). */
    cameraNonce: Int = 0,
    paddingTopDp: Int = 0,
    paddingBottomDp: Int = 0,
    /** Faixa coberta à esquerda (painel lateral da navegação em paisagem). */
    paddingStartDp: Int = 0,
    interactive: Boolean = true,
    onLongPress: ((LatLon) -> Unit)? = null,
    onFuelStationClick: (ResolvedFuelStation) -> Unit = {},
    /** Toque num boneco: recebe o id da sessão (aleatório, sem nome). */
    onNearbyClick: (String) -> Unit = {},
    /** Toque no ponto de uma proposta: recebe o id do encontro. */
    onProposalClick: (String) -> Unit = {},
    /** Toque no pino de um lugar sugerido: recebe o id (o mesmo da lista). */
    onLugarClick: (String) -> Unit = {},
    /** Toque em espaço vazio do mapa com um lugar escolhido. */
    onLugarDeselecionar: () -> Unit = {},
    /** Toque no pino de um aviso da comunidade: recebe o id do aviso. */
    onAvisoClick: (String) -> Unit = {},
    /** Toque em espaço vazio do mapa (nenhum pino tocado): fecha o cartão do aviso, por exemplo. */
    onMapaVazioClick: () -> Unit = {},
    onBoundingBoxChanged: (GeoBox) -> Unit = {},
    onUserGesture: () -> Unit = {},
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    val mapView = remember {
        MapLibre.getInstance(context)
        MapView(context).also {
            it.onCreate(null)
            it.setMaximumFps(30) // fora do modo seguir: menos GPU/bateria (sobe a 60 enquanto segue; ver abaixo)
        }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }

    val latestLongPress by rememberUpdatedState(onLongPress)
    val latestGesture by rememberUpdatedState(onUserGesture)
    val latestFuelStations by rememberUpdatedState(fuelStations)
    val latestFuelClick by rememberUpdatedState(onFuelStationClick)
    val latestNearbyClick by rememberUpdatedState(onNearbyClick)
    val latestProposalClick by rememberUpdatedState(onProposalClick)
    val latestLugarClick by rememberUpdatedState(onLugarClick)
    val latestLugarSelecionado by rememberUpdatedState(lugarSelecionadoId)
    val latestLugarDeselect by rememberUpdatedState(onLugarDeselecionar)
    val latestAvisoClick by rememberUpdatedState(onAvisoClick)
    val latestMapaVazio by rememberUpdatedState(onMapaVazioClick)
    val latestBoxChanged by rememberUpdatedState(onBoundingBoxChanged)
    val smoother = remember { MotionSmoother() }
    // Verdadeiro enquanto o laço por quadro roda: o onCameraIdle (que dispararia 60x/s) é ignorado.
    val loopActive = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    // Acorda o laço quando chega fix ou progresso novo (ele dorme parado e convergido).
    var wake by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycle, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> { mapView.onStop(); smoother.reset() } // volta do 2º plano começa limpo
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onPause()
            mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { m ->
            m.uiSettings.apply {
                setCompassEnabled(false)
                setLogoEnabled(false)
                setAttributionGravity(Gravity.TOP or Gravity.END)
                setAttributionMargins(0, (8 * density).toInt(), (8 * density).toInt(), 0)
            }
            m.addOnMapLongClickListener { ll ->
                latestLongPress?.invoke(LatLon(ll.latitude, ll.longitude)) != null
            }
            m.addOnMapClickListener { latLng ->
                val screenPoint = m.projection.toScreenLocation(latLng)
                val pontos = m.queryRenderedFeatures(screenPoint, "nearby-proposals")
                if (pontos.isNotEmpty()) {
                    pontos.first().getStringProperty("id")?.let { id ->
                        if (id.isNotEmpty()) {
                            latestProposalClick(id)
                            return@addOnMapClickListener true
                        }
                    }
                }
                val bonecosTocados = m.queryRenderedFeatures(screenPoint, LAYER_BONECOS)
                if (bonecosTocados.isNotEmpty()) {
                    bonecosTocados.first().getStringProperty("id")?.let { id ->
                        latestNearbyClick(id)
                        return@addOnMapClickListener true
                    }
                }
                // Avisos da comunidade: acima dos postos e dos lugares (o toque vai para o de cima).
                val avisoPins = m.queryRenderedFeatures(screenPoint, LAYER_AVISOS)
                if (avisoPins.isNotEmpty()) {
                    avisoPins.first().getStringProperty("id")?.let { id ->
                        latestAvisoClick(id)
                        return@addOnMapClickListener true
                    }
                }
                // O posto é desenhado acima dos pinos de lugar: com sobreposição, o toque vai para o de cima.
                val features = m.queryRenderedFeatures(screenPoint, "fuel-symbol")
                if (features.isNotEmpty()) {
                    val stationId = features.first().getStringProperty("id")
                    val foundStation = latestFuelStations.find { it.id == stationId }
                    if (foundStation != null) {
                        latestFuelClick(foundStation)
                        return@addOnMapClickListener true
                    }
                }
                val lugarPins = m.queryRenderedFeatures(screenPoint, LAYER_LUGARES)
                if (lugarPins.isNotEmpty()) {
                    lugarPins.first().getStringProperty("id")?.let { id ->
                        latestLugarClick(id)
                        return@addOnMapClickListener true
                    }
                }
                // Toque em espaço vazio com um lugar escolhido: desmarca (sem consumir o toque).
                if (latestLugarSelecionado != null) latestLugarDeselect()
                latestMapaVazio()
                false
            }
            m.addOnCameraIdleListener {
                if (!loopActive.get()) latestBoxChanged(visibleBox(m))
            }
            m.addOnCameraMoveStartedListener { reason -> if (reason == REASON_API_GESTURE) latestGesture() }
            val startTarget = me?.let { LatLng(it.latitude, it.longitude) } ?: LatLng(-23.5505, -46.6333)
            m.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(startTarget).zoom(14.0).build()))
            val initialBounds = m.projection.visibleRegion.latLngBounds
            latestBoxChanged(
                GeoBox(
                    minLat = minOf(initialBounds.latitudeSouth, initialBounds.latitudeNorth),
                    minLon = minOf(initialBounds.longitudeWest, initialBounds.longitudeEast),
                    maxLat = maxOf(initialBounds.latitudeSouth, initialBounds.latitudeNorth),
                    maxLon = maxOf(initialBounds.longitudeWest, initialBounds.longitudeEast),
                ),
            )
            map = m
        }
    }

    LaunchedEffect(map, interactive) {
        map?.uiSettings?.apply {
            setScrollGesturesEnabled(interactive)
            setZoomGesturesEnabled(interactive)
            setRotateGesturesEnabled(interactive)
            setTiltGesturesEnabled(interactive)
        }
    }

    LaunchedEffect(map, dark) {
        val m = map ?: return@LaunchedEffect
        style = null
        m.setStyle(if (dark) STYLE_DARK else STYLE_LIGHT) { st ->
            setupStyle(st, density, dark, trafficTileUrl)
            style = st
        }
    }

    LaunchedEffect(map, paddingTopDp, paddingBottomDp, paddingStartDp) {
        map?.setPadding((paddingStartDp * density).toInt(), (paddingTopDp * density).toInt(), 0, (paddingBottomDp * density).toInt())
    }

    LaunchedEffect(style, route) {
        style?.getSourceAs<GeoJsonSource>(SRC_ROUTE)?.setGeoJson(lines(listOfNotNull(route)))
    }
    LaunchedEffect(style, altRoutes) {
        style?.getSourceAs<GeoJsonSource>(SRC_ALT)?.setGeoJson(lines(altRoutes))
    }
    LaunchedEffect(style, trail) {
        style?.getSourceAs<GeoJsonSource>(SRC_TRAIL)?.setGeoJson(trailFeatures(trail))
    }
    LaunchedEffect(style, destination) {
        val src = style?.getSourceAs<GeoJsonSource>(SRC_DEST) ?: return@LaunchedEffect
        src.setGeoJson(
            destination?.let { FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat))) }
                ?: FeatureCollection.fromFeatures(emptyList<Feature>()),
        )
    }
    LaunchedEffect(style, friends) {
        val src = style?.getSourceAs<GeoJsonSource>(SRC_FRIENDS) ?: return@LaunchedEffect
        src.setGeoJson(friendsFeatures(friends))
    }
    val rolePorCarro = app.hunter.app.veiculo.LocalTextosDoVeiculo.current.tipo == app.hunter.model.TipoVeiculo.CARRO
    // Bonecos: a cada lista nova cada um anda da posição desenhada até a nova em 2 s (sem extrapolar) e fica parado.
    val alvosBonecos = remember(bonecos, encounterRiders, minhaSessao, rolePorCarro, dark) {
        bonecoFeatures(bonecos, encounterRiders, minhaSessao, if (rolePorCarro) Veiculo.CARRO else Veiculo.MOTO, dark)
    }
    val desenhados = remember(style) { HashMap<String, Pair<Double, Double>>() }
    LaunchedEffect(style, alvosBonecos) {
        val src = style?.getSourceAs<GeoJsonSource>(SRC_NEARBY) ?: return@LaunchedEffect
        val partida = HashMap(desenhados)
        val animar = precisaAnimar(partida, alvosBonecos)
        val inicio = SystemClock.uptimeMillis()
        while (true) {
            val t = if (animar) SystemClock.uptimeMillis() - inicio else DURACAO_BONECO_MS
            val quadro = quadroDosBonecos(partida, alvosBonecos, t)
            desenhados.clear()
            quadro.forEach { desenhados[it.id] = it.lat to it.lon }
            src.setGeoJson(bonecosGeoJson(quadro))
            if (t >= DURACAO_BONECO_MS) break
            delay(BONECO_QUADRO_MS)
        }
    }
    LaunchedEffect(style, proposals, encounterPoint, encounterPointLabel) {
        val src = style?.getSourceAs<GeoJsonSource>(SRC_PROPOSALS) ?: return@LaunchedEffect
        src.setGeoJson(proposalFeatures(proposals, encounterPoint, encounterPointLabel))
    }
    LaunchedEffect(style, nearbySearching, rolePorCarro) {
        style?.getLayer("me-symbol")?.setProperties(iconImage(ownMarkerIcon(nearbySearching, rolePorCarro)))
    }
    LaunchedEffect(style, perigos) {
        val src = style?.getSourceAs<GeoJsonSource>(SRC_PERIGOS) ?: return@LaunchedEffect
        // Placas com o limite do radar: uma imagem por (tipo, limite), registrada só quando ainda não existe.
        perigos.mapNotNullTo(HashSet()) { p -> app.hunter.nav.perigos.rotuloVelocidadeDoRadar(p)?.let { p.tipo to it } }.forEach { (tipo, rotulo) ->
            val id = perigoIconId(tipo, rotulo)
            if (style?.getImage(id) == null) style?.addImage(id, perigoLimiteBitmap(rotulo, (30 * density).toInt()))
        }
        // Monta os pontos fora da thread principal; só o setGeoJson volta a ela (a lista já vem filtrada por raio e com teto).
        val fc = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { perigosFeatures(perigos) }
        src.setGeoJson(fc)
    }
    LaunchedEffect(style, lugares) {
        val src = style?.getSourceAs<GeoJsonSource>(SRC_LUGARES) ?: return@LaunchedEffect
        src.setGeoJson(lugaresFeatures(lugares))
    }
    LaunchedEffect(style, avisos, avisosAgoraMs, avisosDesatualizados) {
        val src = style?.getSourceAs<GeoJsonSource>(SRC_AVISOS) ?: return@LaunchedEffect
        src.setGeoJson(avisosFeatures(avisos, avisosAgoraMs, avisosDesatualizados))
    }
    LaunchedEffect(style, lugarSelecionadoId) {
        style?.getLayer(LAYER_LUGARES)?.setProperties(iconSize(lugarIconSize(lugarSelecionadoId)))
    }
    LaunchedEffect(style, cityAverages) {
        val src = style?.getSourceAs<GeoJsonSource>(SRC_FUEL_CITY) ?: return@LaunchedEffect
        src.setGeoJson(cityAverageFeatures(cityAverages))
    }
    LaunchedEffect(style, stateAverages) {
        val src = style?.getSourceAs<GeoJsonSource>(SRC_FUEL_STATE) ?: return@LaunchedEffect
        src.setGeoJson(stateAverageFeatures(stateAverages))
    }
    LaunchedEffect(style, showTraffic) {
        val layer = style?.getLayer("traffic-layer") ?: return@LaunchedEffect
        layer.setProperties(
            org.maplibre.android.style.layers.PropertyFactory.visibility(
                if (showTraffic) org.maplibre.android.style.layers.Property.VISIBLE else org.maplibre.android.style.layers.Property.NONE,
            ),
        )
    }
    val markerImages = remember(style) { mutableSetOf<String>() }
    LaunchedEffect(style, fuelStations) {
        val st = style ?: return@LaunchedEffect
        val src = st.getSourceAs<GeoJsonSource>(SRC_FUEL) ?: return@LaunchedEffect
        // Uma imagem por bandeira + texto de preço (pino da marca e etiqueta branca), criada na primeira vez que aparece.
        fuelStations.forEach { station ->
            val key = stationMarkerKey(station)
            if (markerImages.add(key)) {
                st.addImage(
                    key,
                    stationMarkerBitmap(
                        density = density,
                        brand = stationBrandOf(station.bandeira, station.nome),
                        priceText = stationMarkerPriceText(station),
                        hasPrice = station.fonte != PriceSource.SEM_PRECO,
                    ),
                )
            }
        }
        src.setGeoJson(fuelStationsFeatures(fuelStations))
    }
    // Movimento estilo Waze: o suavizador recebe os fixes (já filtrados por idade/precisão) e o progresso da
    // navegação; o laço por quadro (abaixo) lê dele a posição, o rumo e o zoom a desenhar.
    val following = (camera as? MapCamera.Follow)?.adaptive == true && me != null
    loopActive.set(following)
    LaunchedEffect(me) {
        me?.let { smoother.onFix(it.toMotionFix(), SystemClock.elapsedRealtimeNanos()) }
        wake++
    }
    val routePath = remember(route) { route?.takeIf { it.size >= 2 }?.let { RoutePath(it) } }
    LaunchedEffect(navProgress, routePath) {
        val pr = navProgress
        smoother.onSnap(
            routePath, pr?.alongM, pr?.deviationM ?: Double.MAX_VALUE, pr?.offRoute ?: true,
            SystemClock.elapsedRealtimeNanos(), pr?.let { LatLon(it.snapLat, it.snapLon) },
        )
        wake++
    }

    // Marcador "eu" a 1 Hz (câmera livre): o laço por quadro cuida dele enquanto segue.
    // O rumo nunca vira 0° por falta de rumo: usa o último válido.
    LaunchedEffect(style, me?.timeMs, me?.latitude, me?.longitude, following) {
        if (following) return@LaunchedEffect
        val src = style?.getSourceAs<GeoJsonSource>(SRC_ME) ?: return@LaunchedEffect
        val f = me?.let {
            val b = if ((it.speedMps ?: 0f) > MOTION_MOVING_ON_MPS && it.bearingDeg != null) it.bearingDeg!!.toDouble()
            else smoother.lastBearing ?: it.bearingDeg?.toDouble() ?: 0.0
            ownFeature(it.latitude, it.longitude, b)
        }
        src.setGeoJson(f?.let { FeatureCollection.fromFeature(it) } ?: FeatureCollection.fromFeatures(emptyList<Feature>()))
    }

    // Enquadramento (rota inteira / viagem).
    LaunchedEffect(map, style, camera, cameraNonce, paddingTopDp, paddingBottomDp, paddingStartDp) {
        val m = map ?: return@LaunchedEffect
        if (style == null) return@LaunchedEffect
        val c = camera
        if (c is MapCamera.Fit && c.points.size >= 2) fit(m, c.points, density)
    }

    // Focar em coordenadas específicas (ex.: amigo).
    LaunchedEffect(map, style, camera, cameraNonce) {
        val m = map ?: return@LaunchedEffect
        if (style == null) return@LaunchedEffect
        val c = camera as? MapCamera.Target ?: return@LaunchedEffect
        val pos = CameraPosition.Builder().target(LatLng(c.lat, c.lon)).zoom(c.zoom).build()
        m.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 700)
    }

    // Câmera e marcador por quadro SÓ na navegação (Follow adaptativo). IDLE/REC mantêm o comportamento de antes
    // (1 Hz com ease curto, 30 fps). O laço só roda com a tela visível (repeatOnLifecycle), é cancelado ao sair
    // da composição ou do modo, e dorme quando tudo convergiu (parado) até chegar fix/progresso novo.
    val latestCamera by rememberUpdatedState(camera)
    val latestMe by rememberUpdatedState(me)
    val latestPadding by rememberUpdatedState(Pair(paddingTopDp, paddingBottomDp))
    LaunchedEffect(following) {
        mapView.setMaximumFps(if (following) 60 else 30)
    }
    LaunchedEffect(map, style, following, cameraNonce) {
        val m = map ?: return@LaunchedEffect
        val st = style ?: return@LaunchedEffect
        if (!following) return@LaunchedEffect
        val meSrc = st.getSourceAs<GeoJsonSource>(SRC_ME)

        fun cameraFor(fr: MotionFrame, c: MapCamera.Follow): CameraPosition {
            val frBearing = fr.bearingDeg
            val bearing = when {
                !c.rotate -> 0.0
                frBearing != null -> frBearing
                else -> m.cameraPosition.bearing
            }
            var target = LatLng(fr.lat, fr.lon)
            if (c.rotate && fr.aheadFraction > 0.0 && frBearing != null) {
                // Marcador no terço inferior: a câmera mira à frente, mais quanto mais rápido.
                // O MapLibre trabalha em dp: altura útil = (pixels ÷ densidade) − padding (dp).
                val usableDp = mapView.height / density.toDouble() - (latestPadding.first + latestPadding.second)
                if (usableDp > 0.0) {
                    val o = offsetLatLon(LatLon(fr.lat, fr.lon), bearing, aheadMeters(fr.aheadFraction, usableDp, fr.zoom, fr.lat, c.tilt))
                    target = LatLng(o.lat, o.lon)
                }
            }
            return CameraPosition.Builder().target(target).zoom(fr.zoom).tilt(c.tilt).bearing(bearing).build()
        }

        fun drawMarker(lat: Double, lon: Double, bearing: Double) {
            meSrc?.setGeoJson(FeatureCollection.fromFeature(ownFeature(lat, lon, bearing)))
        }

        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Volta do segundo plano: realimenta o suavizador (foi zerado no ON_STOP) com o último fix.
            latestMe?.let { smoother.onFix(it.toMotionFix(), SystemClock.elapsedRealtimeNanos()) }
            // Um ease curto único para chegar ao enquadramento (Centralizar, prévia/IDLE -> navegação); depois, por quadro.
            val c0 = latestCamera as? MapCamera.Follow
            val f0 = c0?.let { smoother.frame(SystemClock.elapsedRealtimeNanos(), it.adaptive, it.zoom) }
            if (c0 != null && f0 != null) {
                m.animateCamera(CameraUpdateFactory.newCameraPosition(cameraFor(f0, c0)), ENTRY_EASE_MS.toInt())
                drawMarker(f0.lat, f0.lon, f0.bearingDeg ?: smoother.lastBearing ?: 0.0)
                delay(ENTRY_EASE_MS)
            }
            var lastFrame = 0L
            var lastBoxAt = 0L
            var lastBoxCenter: LatLng? = null
            var shown: Triple<Double, Double, Double>? = null
            var applied: DoubleArray? = null
            var quiet = 0
            var seenWake = -1
            while (currentCoroutineContext().isActive) {
                if (quiet >= 3) {
                    // Parado e convergido: não pede mais quadros até chegar fix ou progresso novo.
                    val seen = seenWake
                    snapshotFlow { wake }.first { it != seen }
                    quiet = 0
                }
                seenWake = wake
                withFrameNanos { frameNanos ->
                    // Telas de 90/120 Hz: pula quadros para ficar em ~60 fps (a câmera não precisa de mais).
                    if (frameNanos - lastFrame < MIN_FRAME_INTERVAL_NS) return@withFrameNanos
                    lastFrame = frameNanos
                    val c = latestCamera as? MapCamera.Follow ?: return@withFrameNanos
                    val fr = smoother.frame(SystemClock.elapsedRealtimeNanos(), c.adaptive, c.zoom)
                    if (fr == null) {
                        // Nenhum fix passou nos filtros (ex.: só impreciso/velho): segue e desenha o ponto bruto.
                        val p = latestMe ?: return@withFrameNanos
                        val raw = CameraPosition.Builder().target(LatLng(p.latitude, p.longitude)).zoom(c.zoom).tilt(c.tilt)
                            .bearing(if (c.rotate) m.cameraPosition.bearing else 0.0).build()
                        m.moveCamera(CameraUpdateFactory.newCameraPosition(raw))
                        drawMarker(p.latitude, p.longitude, smoother.lastBearing ?: p.bearingDeg?.toDouble() ?: 0.0)
                        return@withFrameNanos
                    }
                    m.moveCamera(CameraUpdateFactory.newCameraPosition(cameraFor(fr, c)))

                    // Marcador: só reenvia o GeoJSON se mudou de forma visível (barato).
                    val mb = fr.bearingDeg ?: smoother.lastBearing ?: 0.0
                    val prev = shown
                    if (prev == null || kotlin.math.abs(prev.first - fr.lat) > 1e-7 ||
                        kotlin.math.abs(prev.second - fr.lon) > 1e-7 || angleDistance(prev.third, mb) > 0.5
                    ) {
                        drawMarker(fr.lat, fr.lon, mb)
                        shown = Triple(fr.lat, fr.lon, mb)
                    }

                    // Os postos visíveis seguem atualizando em movimento: o onCameraIdle é ignorado enquanto o laço
                    // roda, então avisa a caixa visível a ≤1 Hz e só se a câmera andou >300 m desde o último aviso.
                    if (frameNanos - lastBoxAt > 1_000_000_000L) {
                        lastBoxAt = frameNanos
                        val ctr = m.cameraPosition.target
                        val lc = lastBoxCenter
                        if (ctr != null && (lc == null || distanceM(LatLon(ctr.latitude, ctr.longitude), LatLon(lc.latitude, lc.longitude)) > 300.0)) {
                            lastBoxCenter = ctr
                            latestBoxChanged(visibleBox(m))
                        }
                    }

                    val now = doubleArrayOf(fr.lat, fr.lon, mb, fr.zoom)
                    val a = applied
                    quiet = if (a != null && kotlin.math.abs(a[0] - now[0]) < 2e-8 && kotlin.math.abs(a[1] - now[1]) < 2e-8 &&
                        angleDistance(a[2], now[2]) < 0.01 && kotlin.math.abs(a[3] - now[3]) < 1e-4
                    ) quiet + 1 else 0
                    applied = now
                }
            }
        }
    }

    // IDLE/REC: como antes (um ease de 1 s por fix, ponto e rumo brutos).
    LaunchedEffect(map, style, camera, cameraNonce, me?.timeMs) {
        val m = map ?: return@LaunchedEffect
        val c = camera as? MapCamera.Follow ?: return@LaunchedEffect
        if (c.adaptive) return@LaunchedEffect
        val p = me ?: return@LaunchedEffect
        val moving = (p.speedMps ?: 0f) > 1.5f && p.bearingDeg != null
        val bearing = when {
            !c.rotate -> 0.0
            moving -> p.bearingDeg!!.toDouble()
            else -> m.cameraPosition.bearing
        }
        val pos = CameraPosition.Builder().target(LatLng(p.latitude, p.longitude)).zoom(c.zoom).tilt(c.tilt).bearing(bearing).build()
        m.easeCamera(CameraUpdateFactory.newCameraPosition(pos), 1000)
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

/** ~60 fps: ignora quadros mais próximos que isto (telas de 90/120 Hz). */
private const val MIN_FRAME_INTERVAL_NS = 14_000_000L

/** Ease curto e único ao entrar no modo seguir da navegação (Centralizar, prévia/IDLE -> navegação). */
private const val ENTRY_EASE_MS = 700L

private fun visibleBox(m: MapLibreMap): GeoBox {
    val r = m.projection.visibleRegion.latLngBounds
    return GeoBox(
        minLat = minOf(r.latitudeSouth, r.latitudeNorth),
        minLon = minOf(r.longitudeWest, r.longitudeEast),
        maxLat = maxOf(r.latitudeSouth, r.latitudeNorth),
        maxLon = maxOf(r.longitudeWest, r.longitudeEast),
    )
}

private fun ownFeature(lat: Double, lon: Double, bearingDeg: Double): Feature =
    Feature.fromGeometry(Point.fromLngLat(lon, lat)).also { it.addNumberProperty("b", bearingDeg) }

private fun TrackPoint.toMotionFix() = MotionFix(latitude, longitude, speedMps, bearingDeg, accuracyM, elapsedRealtimeNanos)

private fun fit(m: MapLibreMap, pts: List<LatLon>, density: Float) {
    try {
        val b = LatLngBounds.Builder().apply { pts.forEach { include(LatLng(it.lat, it.lon)) } }.build()
        val pad = (40 * density).toInt()
        m.animateCamera(CameraUpdateFactory.newLatLngBounds(b, pad, pad, pad, pad), 700)
    } catch (_: Exception) {
        // pontos coincidentes ou mapa sem tamanho ainda: ignora
    }
}

private fun lines(list: List<List<LatLon>>): FeatureCollection =
    FeatureCollection.fromFeatures(
        list.filter { it.size >= 2 }.map { pts ->
            Feature.fromGeometry(LineString.fromLngLats(pts.map { Point.fromLngLat(it.lon, it.lat) }))
        },
    )

private val Slow = intArrayOf(0x4D, 0xA3, 0xFF)
private val Fast = intArrayOf(0xFF, 0x7A, 0x1A)

private fun speedColor(t: Float): String {
    val c = IntArray(3) { (Slow[it] + (Fast[it] - Slow[it]) * t.coerceIn(0f, 1f)).toInt() }
    return "#%02X%02X%02X".format(c[0], c[1], c[2])
}

/** Trilha em trechos, cada um com a cor da velocidade média (azul lento → laranja rápido). */
private fun trailFeatures(points: List<TrackPoint>?): FeatureCollection {
    if (points == null || points.size < 2) return FeatureCollection.fromFeatures(emptyList<Feature>())
    val vmax = maxOf(points.maxOf { it.speedMps ?: 0f }, 1f)
    val chunk = maxOf(2, points.size / 250)
    val out = ArrayList<Feature>()
    var i = 0
    while (i < points.size - 1) {
        val end = minOf(i + chunk, points.size - 1)
        val seg = points.subList(i, end + 1)
        val avg = seg.map { it.speedMps ?: 0f }.average().toFloat() / vmax
        val f = Feature.fromGeometry(LineString.fromLngLats(seg.map { Point.fromLngLat(it.longitude, it.latitude) }))
        f.addStringProperty("c", speedColor(avg))
        out += f
        i = end
    }
    return FeatureCollection.fromFeatures(out)
}

/** Um ponto por perigo, só com o id da imagem do tipo: sem texto (não depende de fonte) e sem dado de pessoa. */
private fun perigosFeatures(perigos: List<app.hunter.nav.perigos.PerigoPonto>): FeatureCollection =
    FeatureCollection.fromFeatures(perigos.map { p ->
        Feature.fromGeometry(Point.fromLngLat(p.lon, p.lat)).also { it.addStringProperty("icon", perigoIconId(p.tipo, app.hunter.nav.perigos.rotuloVelocidadeDoRadar(p))) }
    })

/** Um ponto por aviso: só `id` e a imagem do tipo (com ou sem anel de antigo); nunca quem avisou (o servidor nem manda). */
private fun avisosFeatures(avisos: List<app.hunter.nav.avisos.AvisoComunitario>, agoraMs: Long, desatualizados: Boolean): FeatureCollection =
    FeatureCollection.fromFeatures(avisos.map { a ->
        Feature.fromGeometry(Point.fromLngLat(a.lon, a.lat)).also {
            it.addStringProperty("id", a.id)
            it.addStringProperty("icon", avisoIconId(a.tipo, app.hunter.app.avisos.pinoAntigo(a, agoraMs, desatualizados)))
        }
    })

/** Tamanho do pino: o escolhido (mesmo `id` do cartão da lista) fica maior; os demais, 1x. */
private fun lugarIconSize(selecionadoId: String?): Expression =
    Expression.switchCase(
        Expression.eq(Expression.get("id"), Expression.literal(selecionadoId ?: "")), Expression.literal(1.4f),
        Expression.literal(1f),
    )

/** ~15 quadros por segundo na animação dos bonecos (basta para andar suave por 2 s; até 60 bonecos por conexão). */
private const val BONECO_QUADRO_MS = 66L

/** Bonecos: só `id` (sessão aleatória), `rumo` (ausente: sem seta) e `icone`; nada que identifique a pessoa. */
private fun bonecosGeoJson(bonecos: List<BonecoFeature>): FeatureCollection =
    FeatureCollection.fromFeatures(
        bonecos.map { b ->
            Feature.fromGeometry(Point.fromLngLat(b.lon, b.lat)).also { f ->
                f.addStringProperty("id", b.id)
                b.rumo?.let { f.addNumberProperty("rumo", it) }
                f.addStringProperty("icone", b.icone)
            }
        },
    )

/** Pontos de proposta (rótulo "N de M") e o ponto do encontro ativo; só `id`, rótulo e imagem, nada de pessoa. */
private fun proposalFeatures(proposals: List<Proposta>, encounterPoint: Ponto?, pointLabel: String): FeatureCollection {
    val out = proposals.map { p ->
        val f = p.toProposalFeature()
        Feature.fromGeometry(Point.fromLngLat(f.lon, f.lat)).also {
            it.addStringProperty("id", f.id)
            it.addStringProperty("label", f.label)
            it.addStringProperty("icon", f.icon)
        }
    }.toMutableList()
    if (encounterPoint != null) {
        out += Feature.fromGeometry(Point.fromLngLat(encounterPoint.lon, encounterPoint.lat)).also {
            it.addStringProperty("id", "")
            it.addStringProperty("label", pointLabel)
            it.addStringProperty("icon", ENCOUNTER_ICON)
        }
    }
    return FeatureCollection.fromFeatures(out)
}

private fun friendsFeatures(friends: List<FriendMarker>): FeatureCollection {
    if (friends.isEmpty()) return FeatureCollection.fromFeatures(emptyList())
    val features = friends.map { f ->
        val label = if (f.timeAgoText.isNotBlank()) "${f.name} · ${f.timeAgoText}" else f.name
        val feat = Feature.fromGeometry(Point.fromLngLat(f.lon, f.lat))
        feat.addStringProperty("id", f.uid)
        feat.addStringProperty("name", f.name)
        feat.addStringProperty("timeAgo", f.timeAgoText)
        feat.addStringProperty("label", label)
        feat.addNumberProperty("b", (f.bearing ?: 0f).toDouble())
        feat.addStringProperty("icon", if (f.carro) "friend-car" else "friend-bike")
        feat
    }
    return FeatureCollection.fromFeatures(features)
}

private fun setupStyle(st: Style, density: Float, dark: Boolean, trafficTileUrl: String?) {
    // Trânsito: imagens em cima do mapa-base, mas abaixo dos nomes de ruas e das nossas camadas. Começa escondida.
    if (trafficTileUrl != null) {
        val tiles = org.maplibre.android.style.sources.TileSet("2.2.0", trafficTileUrl).apply {
            minZoom = 8f
            maxZoom = 16f
            attribution = "© TomTom"
        }
        st.addSource(org.maplibre.android.style.sources.RasterSource("traffic-src", tiles, 512))
        val layer = org.maplibre.android.style.layers.RasterLayer("traffic-layer", "traffic-src").withProperties(
            org.maplibre.android.style.layers.PropertyFactory.rasterOpacity(0.9f),
            org.maplibre.android.style.layers.PropertyFactory.visibility(org.maplibre.android.style.layers.Property.NONE),
        )
        val firstSymbol = st.layers.firstOrNull { it is SymbolLayer }?.id
        if (firstSymbol != null) st.addLayerBelow(layer, firstSymbol) else st.addLayer(layer)
    }
    st.addImage("me", meBitmap(density))
    st.addImage("friend-bike", friendBikeBitmap(density))
    st.addImage("friend-car", carBitmap(density, proprio = false))
    st.addImage("fuel-station", fuelStationBitmap(density))
    app.hunter.nav.perigos.Perigo.values().forEach { st.addImage(perigoIconId(it), perigoBitmap(it, (30 * density).toInt())) }
    // Uma imagem por variante (não por pessoa). A moto laranja do próprio usuário é o marcador "me".
    app.hunter.nav.lugares.TipoLugar.values().forEach { st.addImage(lugarIconId(it), lugarBitmap(it, (34 * density).toInt())) }
    app.hunter.nav.avisos.TipoAviso.entries.forEach { t ->
        listOf(false, true).forEach { antigo -> st.addImage(avisoIconId(t, antigo), avisoBitmap(t, (38 * density).toInt(), antigo)) }
    }
    st.addImage(OWN_ICON_SEARCHING, riderBitmap(density))
    st.addImage(app.hunter.app.nearby.OWN_ICON_SEARCHING_CARRO, carBitmap(density, proprio = true))
    // Bonecos do tema deste estilo (o estilo é recarregado ao trocar de tema): moto e carro, com e sem anel, e a seta.
    Veiculo.entries.forEach { v ->
        listOf(false, true).forEach { anel ->
            st.addImage(chaveDoIcone(v, anel, dark), bonecoBitmap(v, anel, dark, (BONECO_ALTURA_DP * density).toInt()))
        }
    }
    st.addImage(chaveDaSeta(dark), setaBitmap(dark, (SETA_LADO_DP * density).toInt()))
    st.addImage(PROPOSAL_ICON, encounterPinBitmap(density, PIN_NORMAL))
    st.addImage(PROPOSAL_ICON_COMBINA, encounterPinBitmap(density, PIN_COMBINA))
    st.addImage(ENCOUNTER_ICON, encounterPinBitmap(density, PIN_ENCONTRO))
    listOf(SRC_ALT, SRC_ROUTE, SRC_TRAIL, SRC_DEST, SRC_FRIENDS, SRC_NEARBY, SRC_PROPOSALS, SRC_ME, SRC_FUEL, SRC_FUEL_STATE, SRC_FUEL_CITY, SRC_PERIGOS, SRC_LUGARES, SRC_AVISOS).forEach { st.addSource(GeoJsonSource(it)) }

    st.addLayer(
        LineLayer("alt-line", SRC_ALT).withProperties(
            lineColor(if (dark) "#7C8794" else "#8A94A0"), lineWidth(6f), lineOpacity(0.75f), lineCap("round"), lineJoin("round"),
        ),
    )
    st.addLayer(
        LineLayer("route-casing", SRC_ROUTE).withProperties(
            lineColor(if (dark) "#1A0B00" else "#FFFFFF"), lineWidth(12f), lineCap("round"), lineJoin("round"),
        ),
    )
    st.addLayer(
        LineLayer("route-line", SRC_ROUTE).withProperties(lineColor("#FF7A1A"), lineWidth(7f), lineCap("round"), lineJoin("round")),
    )
    st.addLayer(
        LineLayer("trail-casing", SRC_TRAIL).withProperties(
            lineColor(if (dark) "#0B0D10" else "#FFFFFF"), lineWidth(10f), lineCap("round"), lineJoin("round"),
        ),
    )
    st.addLayer(
        LineLayer("trail-line", SRC_TRAIL).withProperties(
            lineColor(Expression.get("c")), lineWidth(6f), lineCap("round"), lineJoin("round"),
        ),
    )
    st.addLayer(
        CircleLayer("dest-circle", SRC_DEST).withProperties(
            circleRadius(11f), circleColor("#FF7A1A"), circleStrokeColor("#FFFFFF"), circleStrokeWidth(4f),
        ),
    )
    // Perigos (radar, lombada, travessia): abaixo dos pinos de posto e dos demais símbolos, e só os toques existentes valem.
    st.addLayer(
        SymbolLayer("hazards", SRC_PERIGOS).withProperties(
            iconImage(Expression.get("icon")),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ).also { it.minZoom = PERIGO_MIN_ZOOM },
    )
    // Sugestões de lugares do rolê: acima dos perigos e abaixo dos postos; a fonte fica vazia fora de um rolê aberto.
    st.addLayer(
        SymbolLayer(LAYER_LUGARES, SRC_LUGARES).withProperties(
            iconImage(Expression.get("icon")),
            org.maplibre.android.style.layers.PropertyFactory.iconAnchor(org.maplibre.android.style.layers.Property.ICON_ANCHOR_BOTTOM),
            iconSize(lugarIconSize(null)),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ),
    )
    // Marcador do posto: pino da bandeira + etiqueta de preço, uma imagem por posto (ver FuelMarkers.kt).
    st.addLayer(
        SymbolLayer("fuel-symbol", SRC_FUEL).withProperties(
            iconImage(Expression.get("icon")),
            org.maplibre.android.style.layers.PropertyFactory.iconAnchor(org.maplibre.android.style.layers.Property.ICON_ANCHOR_BOTTOM),
            org.maplibre.android.style.layers.PropertyFactory.symbolSortKey(Expression.get("z")),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ).also { it.minZoom = STATION_MIN_ZOOM },
    )
    // Avisos da comunidade: camada própria acima dos postos (o que a pessoa precisa ver na estrada), ancorada pela ponta do pino.
    st.addLayer(
        SymbolLayer(LAYER_AVISOS, SRC_AVISOS).withProperties(
            iconImage(Expression.get("icon")),
            org.maplibre.android.style.layers.PropertyFactory.iconAnchor(org.maplibre.android.style.layers.Property.ICON_ANCHOR_BOTTOM),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ).also { it.minZoom = AVISO_MIN_ZOOM },
    )
    st.addLayer(
        SymbolLayer("fuel-state", SRC_FUEL_STATE).withProperties(
            textField(Expression.get("label")),
            textFont(arrayOf("Noto Sans Bold")),
            textSize(13f),
            textColor(if (dark) "#FFFFFF" else "#0F172A"),
            textHaloColor(if (dark) "#0B0D10" else "#FFFFFF"),
            textHaloWidth(2f),
            textAllowOverlap(true),
        ).also { it.maxZoom = CITY_MIN_ZOOM },
    )
    st.addLayer(
        SymbolLayer("fuel-city", SRC_FUEL_CITY).withProperties(
            textField(Expression.get("label")),
            textFont(arrayOf("Noto Sans Bold")),
            textSize(12f),
            textColor(if (dark) "#FFFFFF" else "#0F172A"),
            textHaloColor(if (dark) "#0B0D10" else "#FFFFFF"),
            textHaloWidth(2f),
            textAllowOverlap(false),
        ).also {
            it.minZoom = CITY_MIN_ZOOM
            it.maxZoom = STATION_MIN_ZOOM
        },
    )
    st.addLayer(
        SymbolLayer("friends-symbol", SRC_FRIENDS).withProperties(
            iconImage(Expression.get("icon")),
            iconRotate(Expression.get("b")),
            iconRotationAlignment("map"),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ),
    )
    st.addLayer(
        SymbolLayer("friends-label", SRC_FRIENDS).withProperties(
            textField(Expression.get("label")),
            textFont(arrayOf("Noto Sans Bold")),
            textSize(11f),
            textColor(if (dark) "#FFFFFF" else "#0F172A"),
            textHaloColor(if (dark) "#0B0D10" else "#FFFFFF"),
            textHaloWidth(2f),
            textAnchor("top"),
            textOffset(arrayOf(0f, 1.6f)),
            textAllowOverlap(true),
            textIgnorePlacement(false),
        ),
    )
    // Boneco sempre de frente (nunca gira), com o centro da base no ponto: âncora embaixo, descida da parte abaixo da base.
    st.addLayer(
        SymbolLayer(LAYER_BONECOS, SRC_NEARBY).withProperties(
            iconImage(Expression.get("icone")),
            org.maplibre.android.style.layers.PropertyFactory.iconAnchor(org.maplibre.android.style.layers.Property.ICON_ANCHOR_BOTTOM),
            iconOffset(arrayOf(0f, BONECO_ALTURA_DP * BONECO_BASE_ABAIXO)),
            iconRotationAlignment("viewport"),
            iconPitchAlignment("viewport"),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ),
    )
    // Seta da base ACIMA do boneco: apontando para cima (navegação seguindo o rumo) ela passa à frente do corpo e continua
    // visível pelo contorno. Deitada no chão e girando com o rumo; só quem tem rumo.
    st.addLayer(
        SymbolLayer(LAYER_SETAS, SRC_NEARBY).withProperties(
            iconImage(chaveDaSeta(dark)),
            iconRotate(Expression.get("rumo")),
            iconRotationAlignment("map"),
            iconPitchAlignment("map"),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
        ).also { it.setFilter(Expression.has("rumo")) },
    )
    st.addLayer(
        SymbolLayer("nearby-proposals", SRC_PROPOSALS).withProperties(
            iconImage(Expression.get("icon")),
            iconAllowOverlap(true),
            iconIgnorePlacement(true),
            textField(Expression.get("label")),
            textFont(arrayOf("Noto Sans Bold")),
            textSize(12f),
            textColor(if (dark) "#FFFFFF" else "#0F172A"),
            textHaloColor(if (dark) "#0B0D10" else "#FFFFFF"),
            textHaloWidth(2f),
            textAnchor("top"),
            textOffset(arrayOf(0f, 1.2f)),
            textAllowOverlap(true),
            textIgnorePlacement(true),
        ),
    )
    st.addLayer(
        SymbolLayer("me-symbol", SRC_ME).withProperties(
            iconImage("me"), iconRotate(Expression.get("b")), iconRotationAlignment("map"),
            iconAllowOverlap(true), iconIgnorePlacement(true),
        ),
    )
}

/** Formata o preço principal do posto para exibição na pílula do mapa (ex: "R$ 5,79" ou "~R$ 5,82"). */
fun formatStationMapPrice(station: ResolvedFuelStation): String {
    val price = station.precoGasolina ?: station.precoEtanol ?: station.precoDiesel
    if (price == null || !price.isFinite() || price <= 0.0) return "-"
    val formatted = String.format(Locale.forLanguageTag("pt-BR"), "R$ %.2f", price)
    return when (station.fonte) {
        PriceSource.POSTO_ANP -> formatted
        PriceSource.MEDIA_MUNICIPAL, PriceSource.MEDIA_ESTADUAL -> "~$formatted"
        PriceSource.SEM_PRECO -> "-"
    }
}

/** Médias por município da ANP como rótulos ("Serra\n~R$ 6,21"), usadas no zoom intermediário. */
fun cityAverageFeatures(cities: List<app.hunter.app.fuel.CityAverage>): FeatureCollection {
    val features = cities.mapNotNull { c ->
        val price = c.gasolina ?: return@mapNotNull null
        val f = Feature.fromGeometry(Point.fromLngLat(c.lon, c.lat))
        f.addStringProperty("label", c.name + "\n" + String.format(Locale.forLanguageTag("pt-BR"), "~R$ %.2f", price))
        f
    }
    return FeatureCollection.fromFeatures(features)
}

/** Médias estaduais da ANP como rótulos ("ES
R$ 6,48"), usadas na vista aberta do mapa. */
fun stateAverageFeatures(states: List<app.hunter.app.fuel.StateAverage>): FeatureCollection {
    val features = states.mapNotNull { st ->
        val price = st.gasolina ?: return@mapNotNull null
        val f = Feature.fromGeometry(Point.fromLngLat(st.lon, st.lat))
        f.addStringProperty("label", st.uf + "\n" + String.format(Locale.forLanguageTag("pt-BR"), "~R$ %.2f", price))
        f
    }
    return FeatureCollection.fromFeatures(features)
}

/** Converte lista de postos resolvidos em FeatureCollection para o MapLibre GeoJsonSource. */
fun fuelStationsFeatures(stations: List<ResolvedFuelStation>): FeatureCollection {
    if (stations.isEmpty()) return FeatureCollection.fromFeatures(emptyList<Feature>())
    val features = stations.map { station ->
        val feature = Feature.fromGeometry(Point.fromLngLat(station.lon, station.lat))
        feature.addStringProperty("id", station.id)
        feature.addStringProperty("icon", stationMarkerKey(station))
        feature.addNumberProperty("z", if (station.fonte == PriceSource.SEM_PRECO) 0 else 1) // com preço fica por cima
        feature.addStringProperty("price", formatStationMapPrice(station))
        feature.addStringProperty("name", station.nome)
        feature.addStringProperty("source", station.fonte.name)
        feature
    }
    return FeatureCollection.fromFeatures(features)
}

/** Marcador de posto de combustível: fundo Midnight Navy, anel tonal e ícone de bomba de combustível. */
private fun fuelStationBitmap(density: Float): Bitmap {
    val size = (36 * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Fundo circular Midnight Navy
    paint.style = Paint.Style.FILL
    paint.color = 0xFF141C2B.toInt()
    c.drawCircle(cx, cx, size * 0.46f, paint)

    // Borda tonal Novare Orange
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 2.5f * density
    paint.color = 0xFFFF7A1A.toInt()
    c.drawCircle(cx, cx, size * 0.44f, paint)

    // Corpo da bomba
    paint.style = Paint.Style.FILL
    paint.color = 0xFFFFFFFF.toInt()
    val left = cx - size * 0.16f
    val top = cx - size * 0.20f
    val right = cx + size * 0.08f
    val bottom = cx + size * 0.22f
    c.drawRect(left, top, right, bottom, paint)

    // Mangueira e bico
    paint.style = Paint.Style.STROKE
    paint.strokeWidth = 1.5f * density
    val hose = Path().apply {
        moveTo(right, top + size * 0.08f)
        lineTo(right + size * 0.10f, top + size * 0.08f)
        lineTo(right + size * 0.10f, bottom - size * 0.04f)
    }
    c.drawPath(hose, paint)

    return bmp
}

/** Marcador de amigo na estrada: halo ciano/azul, anel branco e seta apontando para o norte (gira com o rumo). */
private fun friendBikeBitmap(density: Float): Bitmap {
    val size = (64 * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0x4000B4D8.toInt()
    c.drawCircle(cx, cx, size * 0.48f, paint)
    paint.color = 0xFFFFFFFF.toInt()
    c.drawCircle(cx, cx, size * 0.30f, paint)
    paint.color = 0xFF00B4D8.toInt()
    val arrow = Path().apply {
        moveTo(cx, size * 0.22f)
        lineTo(cx + size * 0.17f, size * 0.66f)
        lineTo(cx, size * 0.54f)
        lineTo(cx - size * 0.17f, size * 0.66f)
        close()
    }
    c.drawPath(arrow, paint)
    return bmp
}

/** Marcador do motociclista: halo laranja, anel branco e seta apontando para o norte (gira com o rumo). */
private fun meBitmap(density: Float): Bitmap {
    val size = (64 * density).toInt()
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val cx = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.color = 0x40FF7A1A
    c.drawCircle(cx, cx, size * 0.48f, paint)
    paint.color = 0xFFFFFFFF.toInt()
    c.drawCircle(cx, cx, size * 0.30f, paint)
    paint.color = 0xFFFF7A1A.toInt()
    val arrow = Path().apply {
        moveTo(cx, size * 0.22f)
        lineTo(cx + size * 0.17f, size * 0.66f)
        lineTo(cx, size * 0.54f)
        lineTo(cx - size * 0.17f, size * 0.66f)
        close()
    }
    c.drawPath(arrow, paint)
    return bmp
}
