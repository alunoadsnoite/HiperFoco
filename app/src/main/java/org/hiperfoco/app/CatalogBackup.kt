package org.hiperfoco.app

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.time.LocalDateTime

internal object CatalogBackup {
    fun encode(entries: List<UniverseWithTopics>): String = JSONObject()
        .put("exportedAt", LocalDateTime.now().withNano(0).toString())
        .put("universes", JSONArray().apply {
            // A tela ordena universos e subtemas por id. Sem ordenar aqui, o
            // backup sai na ordem que o banco devolve e restaurar troca a ordem.
            for ((universe, topics) in entries.sortedBy { it.universe.id }) {
                put(JSONObject()
                    .put("name", universe.name)
                    .put("icon", universe.icon ?: JSONObject.NULL)
                    .put("color", universe.color)
                    .put("topics", JSONArray().apply {
                        for (topic in topics.sortedBy { it.id }) {
                            put(JSONObject()
                                .put("name", topic.name)
                                .put("note", topic.note ?: JSONObject.NULL)
                                .put("done", topic.done))
                        }
                    }))
            }
        })
        .toString(2)

    fun decode(json: String): List<UniverseWithTopics> {
        val reader = JSONTokener(json)
        val root = reader.nextValue()
        require(root is JSONObject && reader.nextClean() == '\u0000')
        val universes = root.getJSONArray("universes")
        val universeKeys = mutableSetOf<String>()
        return List(universes.length()) { index ->
            val item = universes.getJSONObject(index)
            val color = item.get("color") as? Number ?: throw IllegalArgumentException("color")
            require((color is Int || color is Long) && color.toLong() in 0..0xFFFFFFFFL)
            val universe = Universe(
                name = item.requiredName(),
                icon = item.nullableText("icon"),
                color = color.toLong(),
            )
            require(universeKeys.add(universe.nameKey))
            val topicKeys = mutableSetOf<String>()
            val topics = item.getJSONArray("topics")
            UniverseWithTopics(universe, List(topics.length()) { topicIndex ->
                val entry = topics.getJSONObject(topicIndex)
                val done = entry.get("done")
                require(done is Boolean)
                Topic(0, entry.requiredName(), note = entry.nullableText("note"), done = done).also {
                    require(topicKeys.add(it.nameKey))
                }
            })
        }
    }

    private fun JSONObject.requiredName(): String =
        (get("name") as? String).orEmpty().also { require(it.isNotBlank()) }

    private fun JSONObject.nullableText(key: String): String? =
        get(key).let { if (it == JSONObject.NULL) null else it as? String ?: throw IllegalArgumentException(key) }
}
