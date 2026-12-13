package top.yogiczy.mytv.core.data.entities.vod

enum class VodType(val label: String) {
    TV("电视剧"),
    MOVIE("电影"),
    ANIME("番剧"),
    ;

    companion object {
        fun fromKey(key: String): VodType =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: TV
    }
}

data class VodItem(
    val id: String = "",
    val title: String = "",
    val poster: String = "",
    val year: String = "",
    val rating: String = "",
    val subtitle: String = "",
    val type: VodType = VodType.TV,
) {
    val key: String get() = "${type.name}:$id"
}

data class VodDetail(
    val item: VodItem = VodItem(),
    val intro: String = "",
    val directors: List<String> = emptyList(),
    val actors: List<String> = emptyList(),
    val episodesCount: Int = 0,
)
