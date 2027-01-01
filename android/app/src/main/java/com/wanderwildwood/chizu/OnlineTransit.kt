package com.wanderwildwood.chizu

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import app.organicmaps.BuildConfig
import app.organicmaps.MwmApplication
import app.organicmaps.R
import app.organicmaps.sdk.bookmarks.data.BookmarkManager
import app.organicmaps.sdk.bookmarks.data.FeatureId
import app.organicmaps.sdk.bookmarks.data.MapObject
import app.organicmaps.sdk.Router
import app.organicmaps.sdk.routing.RoutingController
import com.wanderwildwood.chizu.ui.DarkAlertDialogBuilder
import com.wanderwildwood.chizu.ui.TransitActivity
import com.wanderwildwood.chizu.ui.TransitModel
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Bus and train connections from a timetable server, in place of the subway routes worked out on
 * the phone.
 *
 * Off until asked for: the first press on the planner's subway button asks once whether the start,
 * the destination and the time to leave may be sent to Transitous. After a yes that button opens the
 * list of connections; after a no it does what it always did. Settings holds the switch and the
 * address of a server of one's own (MOTIS, the software Transitous runs).
 *
 * Transitous is run by volunteers and asks to be used lightly: one request for each thing the
 * person asks for, never again on its own, nothing fetched ahead, and every request says who
 * sends it ([TransitPlan.userAgent]).
 */
object OnlineTransit {
    private const val PREFS = "atlas.online"
    private const val KEY_ON = "transit.on" // Absent until the person has answered the question.
    private const val KEY_SERVER = "transit.server"

    /** Where Transitous lists whose timetables it holds; it asks apps to show this link. */
    const val SOURCES = "https://transitous.org/sources/"

    // One try for each request: a failed one is said, and asked again only by the person.
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @JvmStatic
    fun isOn(context: Context): Boolean = prefs(context).getBoolean(KEY_ON, false)

    @JvmStatic
    fun setOn(context: Context, on: Boolean) = prefs(context).edit().putBoolean(KEY_ON, on).apply()

    private fun wasAsked(context: Context): Boolean = prefs(context).contains(KEY_ON)

    /** The address of a server of one's own; empty means Transitous. */
    @JvmStatic
    fun server(context: Context): String = prefs(context).getString(KEY_SERVER, "").orEmpty()

    @JvmStatic
    fun setServer(context: Context, address: String) {
        val clean = OnlineRoutes.cleanServer(address)
        prefs(context).edit().apply { if (clean.isEmpty()) remove(KEY_SERVER) else putString(KEY_SERVER, clean) }.apply()
    }

    /**
     * A press on the planner's subway button. Returns true when it is dealt with here (the
     * question is up, or the connections are being listed); false leaves the button to do what it
     * does without this. [offline] is that, for a no to the question.
     */
    @JvmStatic
    fun onModeSelected(activity: Activity, offline: Runnable): Boolean {
        if (wasAsked(activity)) {
            if (!isOn(activity)) return false
            open(activity)
            return true
        }
        DarkAlertDialogBuilder(activity, R.style.MwmTheme_M3_AlertDialog)
            .setTitle(R.string.online_transit_ask_title)
            .setMessage(R.string.online_transit_ask_body)
            .setPositiveButton(R.string.online_transit_use) { _, _ ->
                setOn(activity, true)
                open(activity)
            }
            .setNegativeButton(R.string.online_transit_no) { _, _ ->
                setOn(activity, false)
                offline.run()
            }
            .show()
        return true
    }

    // The list the connection on the map was chosen from, so going back to it asks the server nothing.
    private var kept: TransitModel? = null

    // The connection to draw once the map is on the screen again. While another screen covers
    // it the map has no surface, and what is changed on it then does not last (the planner's
    // route came back, and the framing was lost).
    private var pending: TransitPlan.Drawing? = null

    /**
     * Shows [itinerary] on the map, chosen from [list]: its line, framed, and none of the planner's
     * own routes; the planner's transit button is the chosen one until the list is closed.
     */
    fun showOnMap(list: TransitModel, itinerary: TransitPlan.Itinerary) {
        RoutingController.get().showConnection()
        pending = TransitPlan.drawing(itinerary)
        kept = list
        walk = null
    }

    // The trip whose list a walk's directions were asked from, and those directions' own two ends:
    // going back from them comes back to the list, as long as they are what the planner holds.
    private class WalkShown(val list: TransitModel, val start: MapObject, val end: MapObject, val router: Router, val from: MapObject, val to: MapObject)

    private var walk: WalkShown? = null

    // The walk to ask the map the way for, once it is on the screen again.
    private var pendingWalk: WalkShown? = null

    /**
     * Atlas's own walking directions for part [index] of [itinerary], in the route planner. A walk at
     * either end of the trip keeps the trip's own point there; one that begins where the phone is
     * now begins at my position, so it can be followed.
     */
    fun walkOnMap(context: Context, list: TransitModel, itinerary: TransitPlan.Itinerary, index: Int) {
        val routing = RoutingController.get()
        val start = routing.startPoint ?: return
        val end = routing.endPoint ?: return
        val leg = itinerary.legs[index]
        val here = MwmApplication.from(context).locationHelper.myPosition
        val from = when {
            here != null && TransitPlan.meters(here.lat, here.lon, leg.from.lat, leg.from.lon) < NEAR_METERS -> here
            index == 0 -> start
            else -> stop(leg.from)
        }
        val to = if (index == itinerary.legs.lastIndex) end else stop(leg.to)
        pending = null
        pendingWalk = WalkShown(list, start, end, if (routing.isConnectionShown) routing.routerBeforeConnection else routing.lastRouterType, from, to)
    }

    // Near enough to a stop to be setting out from it.
    private const val NEAR_METERS = 150.0

    private fun stop(place: TransitPlan.Place): MapObject =
        MapObject.createMapObject(FeatureId.EMPTY, MapObject.API_POINT, place.name, "", place.lat, place.lon)

    /** True while the planner still holds the walk it was given: another start, end or mode is a trip of its own. */
    private fun walkStillShown(shown: WalkShown): Boolean {
        val routing = RoutingController.get()
        return routing.isPlanning && routing.lastRouterType == Router.Pedestrian &&
            samePlace(routing.startPoint, shown.from) && samePlace(routing.endPoint, shown.to)
    }

    // The planner hands its points back rounded in the last digits, so they are compared as places.
    private fun samePlace(held: MapObject?, given: MapObject): Boolean =
        held != null && TransitPlan.meters(held.lat, held.lon, given.lat, given.lon) < 2.0

    /** The map is on the screen again (MwmActivity): the connection or the walk chosen meanwhile goes on it. */
    @JvmStatic
    fun drawPending() {
        pendingWalk?.let { asked ->
            pendingWalk = null
            kept = null
            walk = asked
            RoutingController.get().prepare(asked.from, asked.to, Router.Pedestrian)
            return
        }
        val drawn = pending ?: return
        pending = null
        if (!RoutingController.get().isConnectionShown) return
        BookmarkManager.nativeShowConnectionLine(drawn.coords, drawn.counts, drawn.walks)
    }

    /** Back on the map: while a connection or one of its walks is shown, its list again. False when none is. */
    @JvmStatic
    fun backToList(activity: Activity): Boolean {
        walk?.let { shown ->
            walk = null
            if (walkStillShown(shown)) {
                // The trip's own start and end come back first: the list is theirs.
                RoutingController.get().prepare(shown.start, shown.end, shown.router)
                returning = shown.list
                open(activity)
                return true
            }
        }
        if (!RoutingController.get().isConnectionShown) return false
        open(activity)
        return true
    }

    // The list to come back to from a walk's directions; taken once.
    private var returning: TransitModel? = null

    /**
     * The list behind the connection on the map, if one is shown, or behind the walk just left:
     * that one comes back at the walk's own connection, where its other walks are.
     */
    fun keptList(): TransitModel? =
        returning?.also { returning = null }
            ?: kept?.takeIf { RoutingController.get().isConnectionShown }?.also { it.open = null }

    /** The list closed: a connection shown goes, and the planner's own route comes back. */
    fun listClosed() {
        kept = null
        RoutingController.get().hideConnection()
    }

    private fun open(activity: Activity) {
        val routing = RoutingController.get()
        val start = routing.startPoint
        val end = routing.endPoint
        if (start == null || end == null) {
            DarkAlertDialogBuilder(activity, R.style.MwmTheme_M3_AlertDialog)
                .setMessage(R.string.online_transit_need_points)
                .setPositiveButton(R.string.close, null)
                .show()
            return
        }
        activity.startActivity(
            TransitActivity.intent(activity, name(activity, start), start.lat, start.lon, name(activity, end), end.lat, end.lon)
        )
    }

    private fun name(context: Context, point: MapObject): String = when {
        point.isMyPosition -> context.getString(app.organicmaps.sdk.R.string.core_my_position)
        point.name.isNotEmpty() -> point.name
        else -> String.format(Locale.ROOT, "%.5f, %.5f", point.lat, point.lon)
    }

    private fun online(context: Context): Boolean {
        val networks = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val active = networks.activeNetwork ?: return false
        return networks.getNetworkCapabilities(active)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ?: false
    }

    /**
     * Asks once for the connections at [url] and hands what came of it to [then] on the main
     * thread. Sends nothing when the phone has no network.
     */
    fun ask(context: Context, url: String, then: (TransitPlan.Result) -> Unit) {
        if (!online(context)) return then(TransitPlan.Result.NoNetwork)
        Thread {
            val result = try {
                val request = Request.Builder().url(url).header("User-Agent", TransitPlan.userAgent(BuildConfig.VERSION_NAME)).build()
                client.newCall(request).execute().use { answer -> TransitPlan.read(answer.code, answer.body?.string().orEmpty()) }
            } catch (e: IOException) {
                TransitPlan.Result.Unreachable
            } catch (e: Exception) {
                // An address that is no address (a server of one's own, mistyped) ends here.
                TransitPlan.Result.Unreachable
            }
            Handler(Looper.getMainLooper()).post { then(result) }
        }.start()
    }
}
