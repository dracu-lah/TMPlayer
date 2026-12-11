package com.tmplayer.demo

import android.content.Context
import com.tmplayer.R
import com.tmplayer.promo.PromoCatalog

/**
 * Every picture the demo library and its clips ask for, by name, to its drawable (CP35). An
 * explicit map instead of `getIdentifier`, so resource shrinking keeps exactly these and a
 * release build still has them.
 */
object DemoPictures {

    private val ids: Map<String, Int> = mapOf(
        "demo_birthday" to R.drawable.demo_birthday,
        "demo_coast" to R.drawable.demo_coast,
        "demo_forest" to R.drawable.demo_forest,
        "demo_kitchen" to R.drawable.demo_kitchen,
        "demo_tutorial" to R.drawable.demo_tutorial,
        "demo_workshop" to R.drawable.demo_workshop,
        "promo_bbb_backdrop" to R.drawable.promo_bbb_backdrop,
        "promo_bbb_poster" to R.drawable.promo_bbb_poster,
        "promo_harbour_lines_backdrop" to R.drawable.promo_harbour_lines_backdrop,
        "promo_harbour_lines_e1" to R.drawable.promo_harbour_lines_e1,
        "promo_harbour_lines_e2" to R.drawable.promo_harbour_lines_e2,
        "promo_harbour_lines_e3" to R.drawable.promo_harbour_lines_e3,
        "promo_harbour_lines_e4" to R.drawable.promo_harbour_lines_e4,
        "promo_harbour_lines_poster" to R.drawable.promo_harbour_lines_poster,
        "promo_monsoon_express_backdrop" to R.drawable.promo_monsoon_express_backdrop,
        "promo_monsoon_express_poster" to R.drawable.promo_monsoon_express_poster,
        "promo_paper_kingdoms_backdrop" to R.drawable.promo_paper_kingdoms_backdrop,
        "promo_paper_kingdoms_poster" to R.drawable.promo_paper_kingdoms_poster,
        "promo_quiet_orbit_backdrop" to R.drawable.promo_quiet_orbit_backdrop,
        "promo_quiet_orbit_poster" to R.drawable.promo_quiet_orbit_poster,
        "promo_saltwater_lanterns_backdrop" to R.drawable.promo_saltwater_lanterns_backdrop,
        "promo_saltwater_lanterns_poster" to R.drawable.promo_saltwater_lanterns_poster,
        "promo_skybound_academy_backdrop" to R.drawable.promo_skybound_academy_backdrop,
        "promo_skybound_academy_e1" to R.drawable.promo_skybound_academy_e1,
        "promo_skybound_academy_e2" to R.drawable.promo_skybound_academy_e2,
        "promo_skybound_academy_e3" to R.drawable.promo_skybound_academy_e3,
        "promo_skybound_academy_e4" to R.drawable.promo_skybound_academy_e4,
        "promo_skybound_academy_poster" to R.drawable.promo_skybound_academy_poster,
        "demo_clip_sintel_backdrop" to R.drawable.demo_clip_sintel_backdrop,
        "demo_clip_tears_backdrop" to R.drawable.demo_clip_tears_backdrop,
    )

    /** Every name the map answers. */
    val names: Set<String> get() = ids.keys

    /** The drawable behind [name], or null for a picture the demo does not ship. */
    fun id(name: String): Int? = ids[name]

    /** The pictures as the library and the canned metadata read them, from [context]'s resources. */
    fun reader(context: Context): PromoCatalog.Pictures {
        val res = context.applicationContext.resources
        val cache = HashMap<String, ByteArray?>()
        return PromoCatalog.Pictures { name ->
            synchronized(cache) {
                cache.getOrPut(name) { ids[name]?.let { id -> res.openRawResource(id).use { it.readBytes() } } }
            }
        }
    }
}
