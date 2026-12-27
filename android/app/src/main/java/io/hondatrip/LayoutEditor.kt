package io.hondatrip

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

internal data class Block(val title: String, val kind: String="", val keys: List<String> = emptyList(),
                          val visible: Boolean=true)

internal val defaults = listOf(Block("Прогрев","heat"),Block("Сцепление","clutch"),
    Block("Двигатель","engine"),Block("Пропуски зажигания","misfires"))

internal fun layoutJson(rows: List<Block>) = JSONArray().apply {
    rows.forEach { b ->
        put(JSONObject().put("title",b.title).put("kind",b.kind)
            .put("keys",JSONArray(b.keys)).put("visible",b.visible))
    }
}.toString()

internal fun readLayout(text: String?): List<Block> = runCatching {
    val json = JSONArray(text ?: return defaults)
    List(json.length()) { i ->
        val b=json.getJSONObject(i)
        val keys=b.getJSONArray("keys")
        Block(b.getString("title"),b.getString("kind"),List(keys.length()) { keys.getString(it) },b.getBoolean("visible"))
    }
}.getOrDefault(defaults).sortedBy { it.kind!="heat" }

internal fun <T> List<T>.move(i: Int, to: Int) = toMutableList().apply {
    if (i in indices && to in indices) add(to,removeAt(i))
}.toList()

@Composable private fun Arrows(index: Int, size: Int, move: (Int)->Unit) {
    IconButton(enabled=index>0,onClick={move(index-1)}) { Icon(Icons.Default.KeyboardArrowUp,"Выше") }
    IconButton(enabled=index<size-1,onClick={move(index+1)}) { Icon(Icons.Default.KeyboardArrowDown,"Ниже") }
}

@Composable internal fun LayoutEditor(original: List<Block>, sensors: List<Sensor>, save: (List<Block>)->Unit, back: ()->Unit) {
    var rows by rememberSaveable(stateSaver=Saver(save={ layoutJson(it) },restore={ readLayout(it) })) { mutableStateOf(original) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    val index=editing
    val lookup=remember(sensors) { sensors.associateBy { it.field.key } }
    if (index!=null) {
        val item=rows.getOrNull(index)
        EditGroup(item ?: Block(""),sensors,{ editing=null }) { block ->
            rows=when {
                block==null -> rows.filterIndexed { i,_ -> i!=index }
                item==null -> (listOf(block)+rows).sortedBy { it.kind!="heat" }
                else -> rows.mapIndexed { i,b -> if (i==index) block else b }
            }
            editing=null
        }
        return
    }
    BackHandler { back() }
    EditorHeader("Моя панель",back,{save(rows)},rows.any { it.visible })
    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        item { Small("Выбери блоки и расположи их в удобном порядке. В свои группы можно добавить любые датчики.") }
        item {
            FilledTonalButton(onClick={editing=rows.size},modifier=Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                Icon(Icons.Default.Add,null)
                Text("Создать группу")
            }
        }
        itemsIndexed(rows) { i,b ->
            Surface(shape=MaterialTheme.shapes.medium,color=sheet) {
                val compact=compactText()
                val controls: @Composable RowScope.()->Unit = {
                    if (b.kind=="") IconButton(onClick={editing=i}) { Icon(Icons.Default.Edit,"Изменить группу",tint=blue) }
                    val pinned=rows.takeWhile { it.kind=="heat" }.size
                    if (b.kind!="heat") Arrows(i-pinned,rows.size-pinned) { rows=rows.move(i,it+pinned) }
                }
                Column(Modifier.fillMaxWidth().padding(vertical=4.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Checkbox(b.visible,{ visible -> rows=rows.mapIndexed { n,x -> if (i==n) b.copy(visible=visible) else x } },
                            modifier=Modifier.semantics { contentDescription=b.title })
                        Column(Modifier.weight(1f).clickable(enabled=b.kind=="") { editing=i }.padding(vertical=8.dp)) {
                            Text(b.title,style=MaterialTheme.typography.titleMedium,color=if (b.visible) ink else muted)
                            if (b.kind=="heat") Small("Закреплён сверху")
                            if (b.kind=="") Small(b.keys.mapNotNull { lookup[it]?.title }.joinToString(" · "))
                        }
                        if (!compact) controls()
                    }
                    if (compact) Row(Modifier.align(Alignment.End),content=controls)
                }
            }
        }
        item { Small("Блоки i-SHIFT видны только в профиле FK2. Настройки панели не влияют на запись.") }
    }
}

@Composable internal fun EditorHeader(title: String, back: ()->Unit, save: ()->Unit, enabled: Boolean) {
    Row(Modifier.fillMaxWidth().heightIn(min=64.dp),verticalAlignment=Alignment.CenterVertically) {
        IconButton(onClick=back) { Icon(Icons.Default.Close,"Отмена") }
        Text(title,Modifier.weight(1f),fontWeight=FontWeight.Bold,fontSize=19.sp,color=ink)
        TextButton(onClick=save,enabled=enabled) { Text("Готово") }
    }
}

@Composable private fun EditGroup(original: Block, catalog: List<Sensor>, back: ()->Unit, apply: (Block?)->Unit) {
    var title by rememberSaveable { mutableStateOf(original.title) }
    var selected by rememberSaveable { mutableStateOf(original.keys) }
    var query by rememberSaveable { mutableStateOf("") }
    var expanded by remember { mutableStateOf<Section?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val lookup = remember(catalog) { catalog.associateBy { it.field.key } }
    val groups = remember(query,catalog) { catalog.filter { it.matches(query) }.groupBy { it.section }.toSortedMap() }
    BackHandler { back() }
    EditorHeader("Группа",back,{ apply(Block(title.trim(),keys=selected)) },title.isNotBlank() && selected.isNotEmpty())
    OutlinedTextField(title,{ title=it.take(36) },label={ Text("Название группы") },
        modifier=Modifier.fillMaxWidth(),singleLine=true,shape=MaterialTheme.shapes.medium)
    OutlinedTextField(query,{ query=it },leadingIcon={Icon(Icons.Default.Search,null)},
        placeholder={ Text("Датчик или код") },trailingIcon={ if (query!="") IconButton(onClick={query=""}) {
            Icon(Icons.Default.Close,"Очистить поиск") } },singleLine=true,
        modifier=Modifier.fillMaxWidth().padding(vertical=10.dp),shape=MaterialTheme.shapes.medium)
    val scroll=androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(query) { scroll.scrollToItem(0) }
    LazyColumn(state=scroll,contentPadding=PaddingValues(bottom=28.dp)) {
        if (query.isBlank()) {
            item { Small("Выбрано  ·  ${selected.size}") }
            itemsIndexed(selected,key={_,k -> k}) { i,key ->
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(lookup[key]?.title ?: key,Modifier.weight(1f),fontSize=14.sp)
                    Arrows(i,selected.size) { selected=selected.move(i,it) }
                    IconButton(onClick={selected=selected-key}) { Icon(Icons.Default.Close,"Убрать из группы") }
                }
            }
            if (original.title!="") item { TextButton(onClick={deleting=true}) { Text("Убрать группу",color=accent) } }
        }
        if (groups.isEmpty()) item { Small("Датчиков по этому запросу нет") }
        for ((section,entries) in groups) {
            val open=expanded==section || query.isNotBlank()
            item {
                Row(Modifier.fillMaxWidth().clickable { expanded=if (open) null else section }.heightIn(min=52.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(section.title,Modifier.weight(1f),color=blue,fontWeight=FontWeight.SemiBold)
                    Small(entries.size.toString())
                    Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,null)
                }
            }
            if (open) items(entries) { sensor ->
                val key=sensor.field.key
                Row(Modifier.fillMaxWidth().clickable { selected=if (key in selected) selected-key else selected+key }
                    .padding(vertical=4.dp).heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically) {
                    Checkbox(key in selected,null)
                    Column(Modifier.padding(start=12.dp)) {
                        Text(sensor.title,fontSize=15.sp)
                        Small("${sensor.field.group} · $key")
                    }
                }
            }
        }
    }
    if (deleting) AlertDialog(onDismissRequest={deleting=false}, title={ Text("Убрать группу с панели?") },
        text={ Text("Записи поездок сохранятся.") },
        confirmButton={ TextButton(onClick={apply(null)}) { Text("Убрать",color=accent) } },
        dismissButton={ TextButton(onClick={deleting=false}) { Text("Назад") } })
}
