package net.voiddev.vessels.client

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking
import net.minecraft.ChatFormatting
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.network.SkillEditPayload
import net.voiddev.vessels.network.SkillRefundPayload
import net.voiddev.vessels.network.SkillUnlockPayload
import net.voiddev.vessels.skills.SkillEffects
import net.voiddev.vessels.skills.SkillNode
import net.voiddev.vessels.skills.EffectEntry
import net.voiddev.vessels.skills.SkillTrees
import org.lwjgl.glfw.GLFW
import java.util.UUID

/**
 * The skill tree screen (default key K). One tab per vessel; click a skill of your own vessel to unlock it.
 *
 * Opped players get an Edit button:
 *  - drag on empty space to box-select (shift adds), click a skill to select it, drag selected skills to move them
 *  - right-click for a menu (New skill here / Set item / Amount / Set parent / Duplicate / Delete ...)
 *  - the side panel edits name, description, amount and item (searchable picker) of the selection
 *  - everything saves automatically
 * Right-drag or middle-drag pans the view.
 */
class SkillScreen : Screen(Component.translatable("vessels.skills.title")) {
    private class MenuEntry(val label: String, val action: () -> Unit)
    private class PickerEntry(val id: String, val name: String, val item: Item?, val key: String, val hint: String = "")

    private companion object {
        const val HALF = 12
        const val PANEL_W = 172
        const val PICKER_W = 244
        const val PICKER_H = 196
        const val PICKER_ROWS = 7
        const val ROW_H = 18

        /** Every item in the registry, sorted by name. Built the first time the picker opens. */
        val catalog: List<PickerEntry> by lazy {
            BuiltInRegistries.ITEM.keySet().mapNotNull { key ->
                val item = BuiltInRegistries.ITEM.getOptional(key).orElse(null) ?: return@mapNotNull null
                if (item == Items.AIR) return@mapNotNull null
                val name = ItemStack(item).hoverName.string
                PickerEntry(key.toString(), name, item, "$name $key".lowercase())
            }.sortedBy { it.name.lowercase() }
        }
    }

    private var view: VesselType = ClientState.vessel ?: VesselType.entries.first()
    private var editMode = false
    private var zoom = 1.0f
    private var panX = 0
    private var panY = 0
    private val selected = LinkedHashSet<String>()

    // dragging / panning / box select
    private var dragOrigin: Map<String, IntArray>? = null
    private var dragStartX = 0
    private var dragStartY = 0
    private var dragMoved = false
    private var panning = false
    private var marquee = false
    private var marqueeAdd = false
    private var mx0 = 0.0
    private var my0 = 0.0
    private var mx1 = 0.0
    private var my1 = 0.0
    private var rightDown = false
    private var rightMoved = false
    private var rightX = 0.0
    private var rightY = 0.0

    // overlays
    private var menu: List<MenuEntry>? = null
    private var menuX = 0
    private var menuY = 0
    /** 0 = none; 1 = click a skill to set as parent; 2 = click skills to toggle "requires"; 3 = toggle "locked out by". */
    private var pickMode = 0
    private var pickerOpen = false
    private var pickerScroll = 0
    private var pickerMatches: List<PickerEntry> = emptyList()

    // auto save
    private var dirty = false
    private var dirtyTicks = 0
    private var everSaved = false
    private var updating = false

    private lateinit var editBtn: Button
    private lateinit var refundBtn: Button
    private var refundArmedUntil = 0L
    private lateinit var nameBox: EditBox
    private lateinit var descBox: EditBox
    private lateinit var costBox: EditBox
    private lateinit var itemBtn: Button
    private lateinit var effectBtn: Button
    private lateinit var valueBox: EditBox
    private lateinit var extrasBox: EditBox
    private lateinit var addEffectBtn: Button
    private lateinit var givesBox: EditBox
    private lateinit var addItemBtn: Button
    private var pickerMode = 0 // 0 = choose cost item, 1 = choose main effect, 2 = add extra effect, 3 = add a given item
    private lateinit var searchBox: EditBox

    private val panelLeft get() = width - PANEL_W - 4
    private val pickerX get() = (width - PICKER_W) / 2
    private val pickerY get() = (height - PICKER_H) / 2

    override fun isPauseScreen(): Boolean = false

    // ---- setup --------------------------------------------------------------------------------------------------------

    override fun init() {
        var x = 6
        for (t in VesselType.entries) {
            addRenderableWidget(
                Button.builder(Component.translatable(t.translationKey)) {
                    flush(); view = t; selected.clear(); panX = 0; panY = 0; zoom = 1.0f; closeOverlays(); refreshFields()
                }.bounds(x, 6, 54, 18).build()
            )
            x += 56
        }
        editBtn = addRenderableWidget(
            Button.builder(Component.translatable("vessels.skills.edit")) {
                flush()
                editMode = !editMode
                selected.clear()
                closeOverlays()
                refreshFields()
            }.bounds(width - 66, 6, 60, 18).build()
        )

        refundBtn = addRenderableWidget(
            Button.builder(Component.translatable("vessels.skills.refund_all")) {
                val now = System.currentTimeMillis()
                if (now < refundArmedUntil) {
                    ClientPlayNetworking.send(SkillRefundPayload())
                    refundArmedUntil = 0L
                } else {
                    refundArmedUntil = now + 3000L
                }
                updateRefundButton()
            }.bounds(6, height - 24, 110, 18).build()
        )

        val px = panelLeft + 4
        nameBox = EditBox(font, px, 62, PANEL_W - 8, 16, Component.literal("name")).also {
            it.setMaxLength(32); it.setHint(Component.literal("Name"))
            it.setResponder { v -> if (!updating) { selNodes().singleOrNull()?.name = v; markDirty() } }
        }
        descBox = EditBox(font, px, 98, PANEL_W - 8, 16, Component.literal("desc")).also {
            it.setMaxLength(120); it.setHint(Component.literal("Description"))
            it.setResponder { v -> if (!updating) { selNodes().singleOrNull()?.desc = v; markDirty() } }
        }
        costBox = EditBox(font, px, 134, 60, 16, Component.literal("amount")).also {
            it.setMaxLength(2); it.setHint(Component.literal("0-64"))
            it.setResponder { v ->
                if (!updating) {
                    val n = v.toIntOrNull()
                    if (n != null) { for (s in selNodes()) s.cost = n.coerceIn(0, SkillTrees.MAX_COST); markDirty() }
                }
            }
        }
        itemBtn = Button.builder(Component.literal("")) { openPicker(0) }.bounds(px, 170, PANEL_W - 8, 20).build()
        effectBtn = Button.builder(Component.literal("")) { openPicker(1) }.bounds(px, 232, PANEL_W - 8, 20).build()
        valueBox = EditBox(font, px, 268, 70, 16, Component.literal("value")).also {
            it.setMaxLength(8); it.setHint(Component.literal("Value"))
            it.setResponder { v ->
                if (!updating) {
                    val n = v.toDoubleOrNull()
                    if (n != null) { for (s in selNodes()) s.value = n.coerceIn(-1000.0, 1000.0); markDirty() }
                }
            }
        }
        extrasBox = EditBox(font, px, 302, PANEL_W - 8, 16, Component.literal("extras")).also {
            it.setMaxLength(300); it.setHint(Component.literal("key=value, key=value"))
            it.setResponder { v ->
                if (!updating) {
                    val list = parseExtras(v)
                    for (s in selNodes()) s.extra = list.map { e -> EffectEntry(e.key, e.value) }
                    markDirty()
                }
            }
        }
        addEffectBtn = Button.builder(Component.literal("+ Add effect from list")) { openPicker(2) }.bounds(px, 320, PANEL_W - 8, 16).build()
        givesBox = EditBox(font, px, 351, PANEL_W - 8, 16, Component.literal("gives")).also {
            it.setMaxLength(300); it.setHint(Component.literal("minecraft:diamond*3, ..."))
            it.setResponder { v ->
                if (!updating) {
                    val list = v.split(",").mapNotNull { s -> SkillTrees.parseGive(s)?.let { g -> "${g.first}*${g.second}" } }.take(8)
                    for (s in selNodes()) s.gives = list
                    markDirty()
                }
            }
        }
        addItemBtn = Button.builder(Component.literal("+ Add item from list")) { openPicker(3) }.bounds(px, 369, PANEL_W - 8, 16).build()
        searchBox = EditBox(font, pickerX + 8, pickerY + 22, PICKER_W - 16, 16, Component.literal("search")).also {
            it.setMaxLength(40); it.setHint(Component.literal("Search items..."))
            it.setResponder { _ -> rebuildMatches(); pickerScroll = 0 }
            it.visible = false; it.active = false
        }
        addRenderableWidget(nameBox)
        addRenderableWidget(descBox)
        addRenderableWidget(costBox)
        addRenderableWidget(itemBtn)
        addRenderableWidget(effectBtn)
        addRenderableWidget(valueBox)
        addRenderableWidget(extrasBox)
        addRenderableWidget(addEffectBtn)
        addRenderableWidget(givesBox)
        addRenderableWidget(addItemBtn)
        addWidget(searchBox) // drawn by hand on top of the picker
        refreshFields()
    }

    private fun updateRefundButton() {
        refundBtn.visible = !editMode
        refundBtn.active = SkillClient.unlocked.isNotEmpty()
        refundBtn.message = Component.translatable(
            if (System.currentTimeMillis() < refundArmedUntil) "vessels.skills.refund_confirm" else "vessels.skills.refund_all"
        )
    }

    override fun tick() {
        updateRefundButton()
        if (dirty && ++dirtyTicks >= 10) flush()
    }

    override fun removed() {
        flush()
    }

    // ---- data helpers -------------------------------------------------------------------------------------------------

    private fun nodes(): MutableList<SkillNode> = SkillClient.tree(view)
    private fun byId(id: String?): SkillNode? = if (id == null) null else nodes().firstOrNull { it.id == id }
    private fun selNodes(): List<SkillNode> = selected.mapNotNull { byId(it) }

    private fun centerX() = (if (editMode) panelLeft else width) / 2
    private fun centerY() = height / 2
    private fun cx(n: SkillNode) = centerX() + panX + (n.x * zoom).toInt()
    private fun cy(n: SkillNode) = centerY() + panY + (n.y * zoom).toInt()
    private fun treeX(mx: Double) = ((mx - centerX() - panX) / zoom).toInt()
    private fun treeY(my: Double) = ((my - centerY() - panY) / zoom).toInt()
    /** Half the size of a node box on screen (shrinks when zoomed out). */
    private fun half() = Math.round(HALF * zoom).coerceIn(3, HALF)

    private fun nodeAt(mx: Double, my: Double): SkillNode? =
        nodes().lastOrNull { Math.abs(mx - cx(it)) <= half() && Math.abs(my - cy(it)) <= half() }

    private fun snap(v: Int) = Math.round(v / 10.0).toInt() * 10

    private fun markDirty() { dirty = true; dirtyTicks = 0 }

    private fun flush() {
        if (!dirty) return
        dirty = false
        everSaved = true
        ClientPlayNetworking.send(SkillEditPayload(view.id, SkillTrees.toJson(nodes())))
    }

    private fun fmt(d: Double): String = if (d == Math.floor(d) && Math.abs(d) < 1e6) d.toLong().toString() else d.toString()

    private fun itemName(item: Item): String = ItemStack(item).hoverName.string

    private fun refreshFields() {
        updating = true
        val sel = selNodes()
        val single = sel.size == 1
        nameBox.value = if (single) sel[0].name else ""
        descBox.value = if (single) sel[0].desc else ""
        costBox.value = if (sel.isNotEmpty() && sel.all { it.cost == sel[0].cost }) sel[0].cost.toString() else ""
        val label = when {
            sel.isEmpty() -> ""
            sel.all { it.item == sel[0].item } -> itemName(SkillTrees.itemOf(sel[0]))
            else -> "Mixed items"
        }
        itemBtn.message = Component.literal("      $label")
        val effLabel = when {
            sel.isEmpty() -> ""
            sel.all { it.effect == sel[0].effect } -> SkillEffects.byKey[sel[0].effect]?.label ?: (if (sel[0].effect.isEmpty()) "(none)" else sel[0].effect)
            else -> "Mixed effects"
        }
        effectBtn.message = Component.literal(effLabel)
        valueBox.value = if (sel.isNotEmpty() && sel.all { it.value == sel[0].value }) fmt(sel[0].value) else ""
        extrasBox.value = if (sel.isNotEmpty() && sel.all { extrasText(it) == extrasText(sel[0]) }) extrasText(sel[0]) else ""
        givesBox.value = if (sel.isNotEmpty() && sel.all { it.gives == sel[0].gives }) sel[0].gives.joinToString(", ") else ""
        updating = false

        val has = editMode && sel.isNotEmpty()
        for (w in listOf(nameBox, descBox)) { w.visible = has && single; w.active = has && single }
        costBox.visible = has; costBox.active = has
        itemBtn.visible = has; itemBtn.active = has
        effectBtn.visible = has; effectBtn.active = has
        valueBox.visible = has; valueBox.active = has
        for (w in listOf(extrasBox, givesBox)) { w.visible = has; w.active = has }
        for (w in listOf(addEffectBtn, addItemBtn)) { w.visible = has; w.active = has }
        editBtn.visible = SkillClient.canEdit
        editBtn.message = Component.translatable(if (editMode) "vessels.skills.done" else "vessels.skills.edit")
    }

    private fun closeOverlays() {
        menu = null; pickMode = 0; closePicker()
    }

    // ---- actions ------------------------------------------------------------------------------------------------------

    private fun addNode(x: Int, y: Int) {
        if (nodes().size >= SkillTrees.MAX_NODES) return
        val n = SkillNode(UUID.randomUUID().toString().substring(0, 8), snap(x), snap(y), "New skill", "", 1, null)
        nodes().add(n)
        selected.clear(); selected.add(n.id)
        refreshFields(); markDirty()
    }

    private fun deleteSelected() {
        val ids = HashSet(selected)
        if (ids.isEmpty()) return
        nodes().removeAll { it.id in ids }
        for (o in nodes()) {
            if (o.parent in ids) o.parent = null
            o.requires = o.requires.filter { it !in ids }
            o.excludes = o.excludes.filter { it !in ids }
        }
        selected.clear()
        refreshFields(); markDirty()
    }

    private fun extrasText(n: SkillNode): String = n.extra.joinToString(", ") { "${it.key}=${fmt(it.value)}" }

    /** "key=value, key" -> entries (a missing value uses the effect's default). */
    private fun parseExtras(text: String): List<EffectEntry> = text.split(",").mapNotNull { part ->
        val bits = part.trim().split("=", limit = 2)
        val key = bits[0].trim()
        if (key.isEmpty()) return@mapNotNull null
        val v = bits.getOrNull(1)?.trim()?.toDoubleOrNull() ?: SkillEffects.byKey[key]?.default ?: 1.0
        EffectEntry(key, v.coerceIn(-1000.0, 1000.0))
    }.take(8)

    private fun duplicateSelected() {
        val src = selNodes()
        if (src.isEmpty() || nodes().size + src.size > SkillTrees.MAX_NODES) return
        val map = HashMap<String, String>()
        for (n in src) map[n.id] = UUID.randomUUID().toString().substring(0, 8)
        val copies = src.map { n ->
            SkillNode(
                map[n.id]!!, n.x + 20, n.y + 20, n.name, n.desc, n.cost, n.parent?.let { map[it] ?: it }, n.item,
                n.requires.map { map[it] ?: it }, n.excludes.map { map[it] ?: it }, n.effect, n.value,
                n.extra.map { EffectEntry(it.key, it.value) }, n.gives.toList(),
            )
        }
        nodes().addAll(copies)
        for (c in copies) for (id in c.excludes) byId(id)?.let { o -> if (c.id !in o.excludes) o.excludes = o.excludes + c.id }
        selected.clear(); copies.forEach { selected.add(it.id) }
        refreshFields(); markDirty()
    }

    private fun adjustCost(delta: Int) {
        for (n in selNodes()) n.cost = (n.cost + delta).coerceIn(0, SkillTrees.MAX_COST)
        refreshFields(); markDirty()
    }

    private fun clearParents() {
        for (n in selNodes()) { n.parent = null; n.requires = emptyList() }
        markDirty()
    }

    private fun clearExcludes() {
        for (n in selNodes()) {
            for (id in n.excludes) byId(id)?.let { o -> o.excludes = o.excludes.filter { it != n.id } } // both directions
            n.excludes = emptyList()
        }
        markDirty()
    }

    /** A skill was clicked while picking: apply it to every selected skill according to [pickMode]. */
    private fun applyPick(target: SkillNode) {
        for (child in selNodes()) {
            if (child.id == target.id) continue
            when (pickMode) {
                1 -> if (!wouldLoop(child, target)) {
                    child.parent = target.id
                    child.requires = child.requires.filter { it != target.id }
                    child.excludes = child.excludes.filter { it != target.id }
                    target.excludes = target.excludes.filter { it != child.id }
                }
                2 -> if (target.id in child.requires || target.id == child.parent) {
                    child.requires = child.requires.filter { it != target.id }
                    if (child.parent == target.id) child.parent = null
                } else if (!wouldLoop(child, target) && child.requires.size < 8) {
                    child.requires = child.requires + target.id
                    child.excludes = child.excludes.filter { it != target.id }
                    target.excludes = target.excludes.filter { it != child.id } // a skill can't both need and lock out another
                }
                3 -> if (target.id in child.excludes) {
                    // Lock-outs go both ways, so removing one removes the other side too.
                    child.excludes = child.excludes.filter { it != target.id }
                    target.excludes = target.excludes.filter { it != child.id }
                } else if (target.id != child.parent && target.id !in child.requires && child.id !in SkillTrees.prereqs(target) && child.excludes.size < 8) {
                    child.excludes = child.excludes + target.id
                    if (child.id !in target.excludes) target.excludes = target.excludes + child.id
                }
            }
        }
        markDirty()
    }

    private fun wouldLoop(child: SkillNode, prereq: SkillNode): Boolean {
        val seen = HashSet<String>()
        val stack = ArrayDeque<SkillNode>()
        stack.add(prereq)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            if (cur.id == child.id) return true
            if (!seen.add(cur.id)) continue
            for (id in SkillTrees.prereqs(cur)) byId(id)?.let { stack.add(it) }
        }
        return false
    }

    private fun selectAll() {
        selected.clear(); nodes().forEach { selected.add(it.id) }
        refreshFields()
    }

    // ---- item picker --------------------------------------------------------------------------------------------------

    private fun effectCatalog(): List<PickerEntry> =
        listOf(PickerEntry("", "(no effect)", null, "none no effect")) +
            SkillEffects.defsFor(view).map { PickerEntry(it.key, it.label, null, "${it.label} ${it.key}".lowercase(), it.unit) }

    private fun openPicker(mode: Int) {
        if (selected.isEmpty()) return
        menu = null
        pickerMode = mode
        pickerOpen = true
        pickerScroll = 0
        searchBox.x = pickerX + 8; searchBox.y = pickerY + 22
        searchBox.visible = true; searchBox.active = true
        searchBox.value = ""
        rebuildMatches()
        focused = searchBox
        searchBox.isFocused = true
    }

    private fun closePicker() {
        pickerOpen = false
        if (::searchBox.isInitialized) { searchBox.visible = false; searchBox.active = false; searchBox.isFocused = false }
    }

    private fun rebuildMatches() {
        val q = searchBox.value.trim().lowercase()
        val base = if (pickerMode == 0 || pickerMode == 3) catalog else effectCatalog()
        pickerMatches = if (q.isEmpty()) base else base.filter { q in it.key }
    }

    private fun chooseItem(e: PickerEntry) {
        if (pickerMode == 0) {
            for (n in selNodes()) n.item = e.id
        } else if (pickerMode == 2) {
            if (e.id.isNotEmpty()) {
                val def = SkillEffects.byKey[e.id]
                for (n in selNodes()) if (n.extra.size < 8 && n.extra.none { it.key == e.id } && n.effect != e.id)
                    n.extra = n.extra + EffectEntry(e.id, def?.default ?: 1.0)
            }
        } else if (pickerMode == 3) {
            for (n in selNodes()) if (n.gives.size < 8) n.gives = n.gives + "${e.id}*1"
        } else {
            val def = SkillEffects.byKey[e.id]
            for (n in selNodes()) {
                n.effect = e.id
                if (e.id.isEmpty()) n.value = 0.0 else if (n.value == 0.0 && def != null) n.value = def.default
            }
        }
        closePicker()
        refreshFields(); markDirty()
    }

    // ---- context menu -------------------------------------------------------------------------------------------------

    private fun openMenu(mx: Double, my: Double) {
        val hit = nodeAt(mx, my)
        val list = ArrayList<MenuEntry>()
        if (hit != null) {
            if (hit.id !in selected) { selected.clear(); selected.add(hit.id); refreshFields() }
            val n = selected.size
            val suf = if (n > 1) " ($n)" else ""
            list += MenuEntry("Set item...$suf") { openPicker(0) }
            list += MenuEntry("Set effect...$suf") { openPicker(1) }
            list += MenuEntry("Amount +1$suf") { adjustCost(1) }
            list += MenuEntry("Amount -1$suf") { adjustCost(-1) }
            list += MenuEntry("Set parent...$suf") { pickMode = 1 }
            list += MenuEntry("Add / remove requirement...$suf") { pickMode = 2 }
            list += MenuEntry("Add / remove lock-out...$suf") { pickMode = 3 }
            list += MenuEntry("Clear requirements$suf") { clearParents() }
            list += MenuEntry("Clear lock-outs$suf") { clearExcludes() }
            list += MenuEntry("Duplicate$suf") { duplicateSelected() }
            list += MenuEntry("Delete$suf") { deleteSelected() }
            list += MenuEntry("Select all") { selectAll() }
        } else {
            val tx = treeX(mx); val ty = treeY(my)
            list += MenuEntry("New skill here") { addNode(tx, ty) }
            list += MenuEntry("Select all") { selectAll() }
            if (selected.isNotEmpty()) list += MenuEntry("Clear selection") { selected.clear(); refreshFields() }
        }
        val w = list.maxOf { font.width(it.label) } + 14
        menu = list
        menuX = mx.toInt().coerceAtMost(width - w - 2)
        menuY = my.toInt().coerceAtMost(height - list.size * 14 - 4)
    }

    private fun menuWidth(): Int = (menu?.maxOfOrNull { font.width(it.label) } ?: 0) + 14

    private fun menuEntryAt(mx: Double, my: Double): MenuEntry? {
        val m = menu ?: return null
        if (mx < menuX || mx >= menuX + menuWidth() || my < menuY) return null
        return m.getOrNull(((my - menuY) / 14).toInt())
    }

    // ---- input --------------------------------------------------------------------------------------------------------

    private fun inPicker(mx: Double, my: Double) =
        mx >= pickerX && mx < pickerX + PICKER_W && my >= pickerY && my < pickerY + PICKER_H

    override fun mouseClicked(mx: Double, my: Double, button: Int): Boolean {
        if (pickerOpen) {
            if (!inPicker(mx, my)) { closePicker(); return true }
            if (searchBox.mouseClicked(mx, my, button)) { focused = searchBox; return true }
            val row = ((my - (pickerY + 44)) / ROW_H).toInt()
            if (my >= pickerY + 44 && row in 0 until PICKER_ROWS) pickerMatches.getOrNull(pickerScroll + row)?.let { chooseItem(it) }
            return true
        }
        val m = menu
        if (m != null) {
            val entry = menuEntryAt(mx, my)
            menu = null
            entry?.action?.invoke()
            return true
        }
        if (super.mouseClicked(mx, my, button)) return true
        if (editMode && mx >= panelLeft) return false
        if (my < 30) return false
        focused = null

        val hit = nodeAt(mx, my)
        if (button == 2) { panning = true; return true }
        if (button == 1) { rightDown = true; rightMoved = false; rightX = mx; rightY = my; return true }
        if (button != 0) return false

        if (pickMode != 0) {
            // Modes 2 and 3 stay active so several skills can be toggled in a row; click empty space or press Esc to finish.
            if (hit != null) applyPick(hit)
            if (hit == null || pickMode == 1) pickMode = 0
            return true
        }
        if (!editMode) {
            if (hit != null) ClientPlayNetworking.send(SkillUnlockPayload(hit.id)) else panning = true
            return true
        }
        if (hit != null) {
            if (hasShiftDown()) {
                if (!selected.remove(hit.id)) selected.add(hit.id)
            } else if (hit.id !in selected) {
                selected.clear(); selected.add(hit.id)
            }
            refreshFields()
            if (hit.id in selected) {
                dragOrigin = selNodes().associate { it.id to intArrayOf(it.x, it.y) }
                dragStartX = treeX(mx); dragStartY = treeY(my)
                dragMoved = false
            }
            return true
        }
        marquee = true
        marqueeAdd = hasShiftDown()
        mx0 = mx; my0 = my; mx1 = mx; my1 = my
        return true
    }

    override fun mouseDragged(mx: Double, my: Double, button: Int, dx: Double, dy: Double): Boolean {
        if (pickerOpen || menu != null) return true
        val origin = dragOrigin
        if (button == 0 && origin != null) {
            val ddx = snap(treeX(mx) - dragStartX)
            val ddy = snap(treeY(my) - dragStartY)
            for ((id, o) in origin) byId(id)?.let { it.x = (o[0] + ddx).coerceIn(-2000, 2000); it.y = (o[1] + ddy).coerceIn(-2000, 2000) }
            if (ddx != 0 || ddy != 0) dragMoved = true
            return true
        }
        if (button == 0 && marquee) { mx1 = mx; my1 = my; return true }
        if (button == 1 && rightDown) {
            if (!rightMoved && Math.hypot(mx - rightX, my - rightY) > 4) rightMoved = true
            if (rightMoved) { panX += dx.toInt(); panY += dy.toInt() }
            return true
        }
        if (panning) { panX += dx.toInt(); panY += dy.toInt(); return true }
        return super.mouseDragged(mx, my, button, dx, dy)
    }

    override fun mouseReleased(mx: Double, my: Double, button: Int): Boolean {
        if (button == 0) {
            if (dragOrigin != null) { if (dragMoved) markDirty(); dragOrigin = null }
            if (marquee) finishMarquee()
        }
        if (button == 1 && rightDown) {
            rightDown = false
            if (!rightMoved && editMode && !pickerOpen) openMenu(mx, my)
        }
        if (button == 0 || button == 2) panning = false
        return super.mouseReleased(mx, my, button)
    }

    private fun finishMarquee() {
        marquee = false
        val x0 = minOf(mx0, mx1); val x1 = maxOf(mx0, mx1)
        val y0 = minOf(my0, my1); val y1 = maxOf(my0, my1)
        if (x1 - x0 < 3 && y1 - y0 < 3) {
            if (!marqueeAdd) selected.clear()
        } else {
            if (!marqueeAdd) selected.clear()
            for (n in nodes()) if (cx(n) in x0.toInt()..x1.toInt() && cy(n) in y0.toInt()..y1.toInt()) selected.add(n.id)
        }
        refreshFields()
    }

    override fun mouseScrolled(mx: Double, my: Double, sx: Double, sy: Double): Boolean {
        if (pickerOpen) {
            val max = (pickerMatches.size - PICKER_ROWS).coerceAtLeast(0)
            pickerScroll = (pickerScroll - sy.toInt()).coerceIn(0, max)
            return true
        }
        // Zoom with the scroll wheel, keeping the point under the cursor where it is.
        if (mx < (if (editMode) panelLeft else width)) {
            val old = zoom
            zoom = (zoom * (if (sy > 0) 1.15f else 1f / 1.15f)).coerceIn(0.12f, 2.0f)
            if (zoom != old) {
                val tx = (mx - centerX() - panX) / old
                val ty = (my - centerY() - panY) / old
                panX = (mx - centerX() - tx * zoom).toInt()
                panY = (my - centerY() - ty * zoom).toInt()
            }
            return true
        }
        return super.mouseScrolled(mx, my, sx, sy)
    }

    override fun keyPressed(keyCode: Int, scanCode: Int, modifiers: Int): Boolean {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (pickerOpen) { closePicker(); return true }
            if (menu != null) { menu = null; return true }
            if (pickMode != 0) { pickMode = 0; return true }
        }
        if (pickerOpen || focused is EditBox) return super.keyPressed(keyCode, scanCode, modifiers)
        if (editMode) {
            if (keyCode == GLFW.GLFW_KEY_DELETE) { deleteSelected(); return true }
            if (keyCode == GLFW.GLFW_KEY_A && hasControlDown()) { selectAll(); return true }
        }
        if (Keybinds.SKILLS.matches(keyCode, scanCode)) { onClose(); return true }
        return super.keyPressed(keyCode, scanCode, modifiers)
    }

    // ---- drawing ------------------------------------------------------------------------------------------------------

    /** The tree and side panel are drawn as the background, so buttons and text boxes render on top. (No vanilla blur.) */
    override fun renderBackground(g: GuiGraphics, mx: Int, my: Int, partial: Float) {
        g.fill(0, 0, width, height, 0xE0101018.toInt())
        val color = 0xFF000000.toInt() or view.rgb
        val list = nodes()
        val ownTree = ClientState.vessel == view

        for (n in list) {
            for (id in SkillTrees.prereqs(n)) {
                val p = byId(id) ?: continue
                val on = n.id in SkillClient.unlocked && p.id in SkillClient.unlocked
                elbow(g, cx(p), cy(p), cx(n), cy(n), if (on) color else 0xFF444455.toInt())
            }
            for (id in n.excludes) {
                val p = byId(id) ?: continue
                elbow(g, cx(p), cy(p), cx(n), cy(n), 0x99CC3344.toInt())
            }
        }
        val h = half()
        for (n in list) {
            val x = cx(n); val y = cy(n)
            if (x < -40 || y < -40 || x > width + 40 || y > height + 40) continue
            val unlocked = n.id in SkillClient.unlocked
            val gate = SkillTrees.gate(n, SkillClient.unlocked)
            val available = ownTree && !unlocked && gate == SkillTrees.Gate.OPEN
            val blocked = !unlocked && gate == SkillTrees.Gate.BLOCKED
            val sel = editMode && n.id in selected
            val border = when {
                sel -> 0xFFFFFFFF.toInt()
                unlocked || available -> color
                blocked -> 0xFF883344.toInt()
                else -> 0xFF555566.toInt()
            }
            val fill = if (unlocked) dim(color) else if (available) 0xFF1E1E2C.toInt() else 0xFF14141C.toInt()
            g.fill(x - h, y - h, x + h, y + h, border)
            if (h >= 6) g.fill(x - h + 2, y - h + 2, x + h - 2, y + h - 2, fill)
            else g.fill(x - h + 1, y - h + 1, x + h - 1, y + h - 1, fill)
            if (zoom >= 0.55f) {
                // The amount is drawn as an item-count decoration so it renders on top of the item texture.
                val icon = ItemStack(SkillTrees.itemOf(n))
                val pose = g.pose()
                pose.pushPose()
                pose.translate(x.toFloat(), y.toFloat(), 0f)
                pose.scale(zoom.coerceAtMost(1f), zoom.coerceAtMost(1f), 1f)
                g.renderItem(icon, -8, -8)
                g.renderItemDecorations(font, icon, -8, -8, if (n.cost > 0) n.cost.toString() else null)
                pose.popPose()
                if (n.effect.isNotEmpty() || n.extra.isNotEmpty() || n.gives.isNotEmpty()) g.drawString(font, "*", x - h + 2, y - h + 2, 0xFFFFD27A.toInt(), true)
            }
            if (zoom >= 0.7f) g.drawCenteredString(font, n.name, x, y + h + 3, if (unlocked) 0xFFFFFFFF.toInt() else 0xFFAAAAAA.toInt())
            else if (zoom >= 0.35f && n.cost == 0) g.drawCenteredString(font, n.name, x, y + h + 3, 0xFFFFD27A.toInt())
        }
        if (marquee) {
            val x0 = minOf(mx0, mx1).toInt(); val x1 = maxOf(mx0, mx1).toInt()
            val y0 = minOf(my0, my1).toInt(); val y1 = maxOf(my0, my1).toInt()
            g.fill(x0, y0, x1, y1, 0x3355AAFF)
            outline(g, x0, y0, x1, y1, 0xFF55AAFF.toInt())
        }
        if (!ownTree && !editMode) {
            val note = Component.translatable("vessels.skills.other_tree")
            g.drawString(font, note, width / 2 - font.width(note) / 2, 30, 0xFF999999.toInt(), false)
        }
        if (editMode) drawPanel(g)
        if (pickMode != 0) {
            val t = when (pickMode) {
                1 -> "Click the skill that should be the parent  (Esc to cancel)"
                2 -> "Click skills to add / remove requirements  (click empty space or Esc when done)"
                else -> "Click skills to add / remove lock-outs  (click empty space or Esc when done)"
            }
            g.drawString(font, t, centerX() - font.width(t) / 2, 30, 0xFFFFD27A.toInt(), true)
        }
    }

    private fun drawPanel(g: GuiGraphics) {
        val x0 = panelLeft
        g.fill(x0, 28, width - 4, height - 4, 0xF0181822.toInt())
        outline(g, x0, 28, width - 4, height - 4, 0xFF33334A.toInt())
        val px = x0 + 6
        val sel = selNodes()
        val status = if (dirty) "Saving..." else if (everSaved) "Saved" else ""
        g.drawString(font, status, x0 + PANEL_W - 4 - font.width(status), 34, if (dirty) 0xFFFFD27A.toInt() else 0xFF77CC77.toInt(), false)
        val title = when {
            sel.isEmpty() -> "Nothing selected"
            sel.size == 1 -> "Editing skill"
            else -> "${sel.size} skills selected"
        }
        g.drawString(font, title, px, 34, 0xFFFFFFFF.toInt(), false)
        if (sel.isNotEmpty()) {
            if (sel.size == 1) {
                g.drawString(font, "Name", px, 51, 0xFF9999AA.toInt(), false)
                g.drawString(font, "Description", px, 87, 0xFF9999AA.toInt(), false)
            }
            g.drawString(font, "Amount", px, 123, 0xFF9999AA.toInt(), false)
            g.drawString(font, "Cost item", px, 159, 0xFF9999AA.toInt(), false)
            g.drawString(font, "Effect when unlocked", px, 222, 0xFF9999AA.toInt(), false)
            g.drawString(font, "Value", px, 257, 0xFF9999AA.toInt(), false)
            g.drawString(font, "More effects (same skill)", px, 291, 0xFF9999AA.toInt(), false)
            g.drawString(font, "Items it gives on unlock", px, 340, 0xFF9999AA.toInt(), false)
            val unit = SkillEffects.byKey[sel[0].effect]?.unit
            if (unit != null && sel.all { it.effect == sel[0].effect }) {
                g.drawString(font, font.plainSubstrByWidth(unit, PANEL_W - 90), px + 76, 272, 0xFF77778A.toInt(), false)
            }
            val reqs = sel.flatMap { SkillTrees.prereqs(it) }.mapNotNull { byId(it)?.name }.distinct()
            val rt = "Requires: " + if (reqs.isEmpty()) "nothing" else reqs.joinToString(", ")
            g.drawString(font, font.plainSubstrByWidth(rt, PANEL_W - 12), px, 196, 0xFF9999AA.toInt(), false)
            val excl = sel.flatMap { it.excludes }.mapNotNull { byId(it)?.name }.distinct()
            val et = "Locked out by: " + if (excl.isEmpty()) "nothing" else excl.joinToString(", ")
            g.drawString(font, font.plainSubstrByWidth(et, PANEL_W - 12), px, 208, 0xFFCC7788.toInt(), false)
        }
        val help = listOf("Drag: box-select  Shift: add", "Right-click: menu  Right-drag: pan", "Del: delete  Ctrl+A: all")
        var hy = height - 8 - help.size * 11
        for (line in help) { g.drawString(font, line, px, hy, 0xFF777788.toInt(), false); hy += 11 }
    }

    override fun render(g: GuiGraphics, mx: Int, my: Int, partial: Float) {
        super.render(g, mx, my, partial)
        if (itemBtn.visible) {
            selNodes().firstOrNull()?.let { g.renderItem(ItemStack(SkillTrees.itemOf(it)), itemBtn.x + 3, itemBtn.y + 2) }
        }
        if (pickerOpen) { drawPicker(g, mx, my); return }
        menu?.let { drawMenu(g, mx, my, it); return }
        if (marquee || dragOrigin != null || rightMoved || panning) return
        if (editMode && mx >= panelLeft) return
        val n = nodeAt(mx.toDouble(), my.toDouble()) ?: return
        val unlocked = n.id in SkillClient.unlocked
        val tip = ArrayList<Component>()
        tip.add(Component.literal(n.name).withStyle { it.withColor(view.rgb) })
        if (n.desc.isNotBlank()) tip.add(Component.literal(n.desc).withStyle(ChatFormatting.GRAY))
        val costItem = SkillTrees.itemOf(n)
        if (n.cost > 0) {
            tip.add(Component.translatable("vessels.skills.cost", n.cost, costItem.description).withStyle(ChatFormatting.GOLD))
            if (!unlocked && !editMode) tip.add(Component.translatable("vessels.skills.have_n", countItem(costItem)).withStyle(ChatFormatting.DARK_AQUA))
        }
        SkillEffects.byKey[n.effect]?.let { d ->
            val amount = if (d.toggle) "" else " " + fmt(n.value)
            tip.add(Component.literal("Effect: ${d.label}$amount").withStyle(ChatFormatting.AQUA))
        }
        for (e in n.extra) SkillEffects.byKey[e.key]?.let { d ->
            tip.add(Component.literal("Effect: ${d.label}${if (d.toggle) "" else " " + fmt(e.value)}").withStyle(ChatFormatting.AQUA))
        }
        for (spec in n.gives) SkillTrees.parseGive(spec)?.let { (id, c) ->
            val item = net.minecraft.core.registries.BuiltInRegistries.ITEM.getOptional(net.minecraft.resources.ResourceLocation.parse(id)).orElse(null)
            if (item != null) tip.add(Component.literal("Gives: ${c}x ").append(item.description).withStyle(ChatFormatting.LIGHT_PURPLE))
        }
        val reqNames = SkillTrees.prereqs(n).mapNotNull { byId(it)?.name }
        if (reqNames.isNotEmpty()) tip.add(Component.translatable("vessels.skills.requires", reqNames.joinToString(", ")).withStyle(ChatFormatting.DARK_GRAY))
        val exclNames = n.excludes.mapNotNull { byId(it)?.name }
        if (exclNames.isNotEmpty()) tip.add(Component.translatable("vessels.skills.excludes", exclNames.joinToString(", ")).withStyle(ChatFormatting.DARK_RED))
        if (!editMode) {
            tip.add(
                when {
                    unlocked -> Component.translatable("vessels.skills.status_unlocked").withStyle(ChatFormatting.GREEN)
                    ClientState.vessel != view -> Component.translatable("vessels.skills.other_tree").withStyle(ChatFormatting.RED)
                    SkillTrees.gate(n, SkillClient.unlocked) == SkillTrees.Gate.BLOCKED -> Component.translatable("vessels.skills.status_blocked").withStyle(ChatFormatting.RED)
                    SkillTrees.gate(n, SkillClient.unlocked) == SkillTrees.Gate.MISSING -> Component.translatable("vessels.skills.status_locked").withStyle(ChatFormatting.RED)
                    else -> Component.translatable("vessels.skills.status_click").withStyle(ChatFormatting.YELLOW)
                }
            )
        }
        g.renderComponentTooltip(font, tip, mx, my)
    }

    private fun drawMenu(g: GuiGraphics, mx: Int, my: Int, list: List<MenuEntry>) {
        val w = menuWidth()
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 400f)
        g.fill(menuX - 1, menuY - 1, menuX + w + 1, menuY + list.size * 14 + 1, 0xFF55556A.toInt())
        g.fill(menuX, menuY, menuX + w, menuY + list.size * 14, 0xFF1A1A26.toInt())
        for ((i, e) in list.withIndex()) {
            val y = menuY + i * 14
            val hover = mx >= menuX && mx < menuX + w && my >= y && my < y + 14
            if (hover) g.fill(menuX, y, menuX + w, y + 14, 0xFF33334A.toInt())
            g.drawString(font, e.label, menuX + 7, y + 3, if (hover) 0xFFFFFFFF.toInt() else 0xFFCCCCDD.toInt(), false)
        }
        g.pose().popPose()
    }

    private fun drawPicker(g: GuiGraphics, mx: Int, my: Int) {
        g.pose().pushPose()
        g.pose().translate(0f, 0f, 400f)
        val px = pickerX; val py = pickerY
        g.fill(0, 0, width, height, 0x88000000.toInt())
        g.fill(px - 1, py - 1, px + PICKER_W + 1, py + PICKER_H + 1, 0xFF55556A.toInt())
        g.fill(px, py, px + PICKER_W, py + PICKER_H, 0xFF1A1A26.toInt())
        g.drawString(font, when (pickerMode) { 0 -> "Choose cost item"; 2 -> "Add an extra effect"; 3 -> "Add an item to give"; else -> "Choose effect" }, px + 8, py + 8, 0xFFFFFFFF.toInt(), false)
        searchBox.render(g, mx, my, 0f)
        val first = selNodes().firstOrNull()
        val current = if (pickerMode == 0) first?.item else if (pickerMode == 1) first?.effect else null
        for (r in 0 until PICKER_ROWS) {
            val e = pickerMatches.getOrNull(pickerScroll + r) ?: break
            val y = py + 44 + r * ROW_H
            val hover = mx >= px && mx < px + PICKER_W && my >= y && my < y + ROW_H
            if (hover) g.fill(px + 2, y, px + PICKER_W - 2, y + ROW_H, 0xFF33334A.toInt())
            else if (e.id == current) g.fill(px + 2, y, px + PICKER_W - 2, y + ROW_H, 0xFF26263A.toInt())
            if (e.item != null) {
                g.renderItem(ItemStack(e.item), px + 8, y + 1)
                g.drawString(font, font.plainSubstrByWidth(e.name, PICKER_W - 40), px + 30, y + 5, 0xFFEEEEFF.toInt(), false)
            } else {
                g.drawString(font, font.plainSubstrByWidth(e.name, PICKER_W - 100), px + 10, y + 5, 0xFFEEEEFF.toInt(), false)
                if (e.hint.isNotEmpty()) {
                    val h = font.plainSubstrByWidth(e.hint, 86)
                    g.drawString(font, h, px + PICKER_W - 8 - font.width(h), y + 5, 0xFF77778A.toInt(), false)
                }
            }
        }
        val count = "${pickerMatches.size} ${if (pickerMode == 0 || pickerMode == 3) "items" else "effects"} - scroll for more"
        g.drawString(font, count, px + 8, py + PICKER_H - 12, 0xFF777788.toInt(), false)
        g.pose().popPose()
    }

    private fun countItem(item: Item): Int {
        val player = minecraft?.player ?: return 0
        val inv = player.inventory
        var n = 0
        for (i in 0 until inv.containerSize) {
            val st = inv.getItem(i)
            if (st.`is`(item)) n += st.count
        }
        return n
    }

    private fun dim(c: Int): Int {
        val r = (c shr 16 and 0xFF) * 6 / 10
        val gr = (c shr 8 and 0xFF) * 6 / 10
        val b = (c and 0xFF) * 6 / 10
        return 0xFF000000.toInt() or (r shl 16) or (gr shl 8) or b
    }

    private fun outline(g: GuiGraphics, x0: Int, y0: Int, x1: Int, y1: Int, c: Int) {
        g.fill(x0, y0, x1, y0 + 1, c); g.fill(x0, y1 - 1, x1, y1, c)
        g.fill(x0, y0, x0 + 1, y1, c); g.fill(x1 - 1, y0, x1, y1, c)
    }

    /** Horizontal from the parent, then vertical to the child. */
    private fun elbow(g: GuiGraphics, x1: Int, y1: Int, x2: Int, y2: Int, color: Int) {
        g.fill(minOf(x1, x2), y1 - 1, maxOf(x1, x2) + 1, y1 + 1, color)
        g.fill(x2 - 1, minOf(y1, y2), x2 + 1, maxOf(y1, y2) + 1, color)
    }
}
