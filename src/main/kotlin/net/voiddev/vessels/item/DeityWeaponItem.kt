package net.voiddev.vessels.item

import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.item.AxeItem
import net.minecraft.world.item.CrossbowItem
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.MaceItem
import net.minecraft.world.item.Rarity
import net.minecraft.world.item.SwordItem
import net.minecraft.world.item.TooltipFlag
import net.minecraft.world.item.Tiers
import net.minecraft.world.item.component.Unbreakable
import net.minecraft.world.item.component.ItemAttributeModifiers
import net.voiddev.vessels.core.VesselType

/**
 * Marker for a weapon that belongs to one deity: only a vessel of [vessel] can craft it, take it out of a container,
 * or pick it up off the ground (see Events.canHandle and the Slot / ItemEntity mixins). The six weapons are real
 * item types so they behave like the vanilla item they are based on: sword, axe, mace, crossbow, trident (spear)
 * and a plain handheld orb. All are unbreakable, so a ritual-made weapon can never be lost to wear.
 */
interface DeityWeaponItem {
    val vessel: VesselType
}

object DeityWeapons {
    fun props(): Item.Properties = Item.Properties().rarity(Rarity.EPIC).fireResistant()
        .component(DataComponents.UNBREAKABLE, Unbreakable(true))

    fun name(base: Component, vessel: VesselType): Component =
        base.copy().withStyle { it.withColor(vessel.rgb).withBold(true) }

    fun tooltip(vessel: VesselType, tooltip: MutableList<Component>) {
        tooltip.add(
            Component.translatable("item.vessels.deity_weapon.tooltip", Component.translatable(vessel.translationKey))
                .withStyle { it.withColor(vessel.rgb) }
        )
        net.voiddev.vessels.power.WeaponAbilities.passives[vessel]?.let {
            tooltip.add(Component.literal("Passive: ${it.name} - ${it.desc}").withStyle { s -> s.withColor(0xAAAAAA) })
        }
        for (a in net.voiddev.vessels.power.WeaponAbilities.forVessel(vessel))
            tooltip.add(Component.literal("${a.name}: ${a.desc}").withStyle { s -> s.withColor(0x888888) })
    }
}

/** A netherite sword (Light). */
class DeitySword(override val vessel: VesselType, props: Item.Properties) :
    SwordItem(Tiers.NETHERITE, props.attributes(SwordItem.createAttributes(Tiers.NETHERITE, 3, -2.4f))), DeityWeaponItem {
    override fun getName(stack: ItemStack): Component = DeityWeapons.name(super.getName(stack), vessel)
    override fun isFoil(stack: ItemStack): Boolean = true
    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) = DeityWeapons.tooltip(vessel, tooltip)
}

/** A netherite axe (Blood): hits hard, disables shields. */
class DeityAxe(override val vessel: VesselType, props: Item.Properties) :
    AxeItem(Tiers.NETHERITE, props.attributes(AxeItem.createAttributes(Tiers.NETHERITE, 5.0f, -3.0f))), DeityWeaponItem {
    override fun getName(stack: ItemStack): Component = DeityWeapons.name(super.getName(stack), vessel)
    override fun isFoil(stack: ItemStack): Boolean = true
    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) = DeityWeapons.tooltip(vessel, tooltip)
}

/** A real mace (Earth): smash attacks, density-style bonus from falling, knockback. */
class DeityMace(override val vessel: VesselType, props: Item.Properties) :
    MaceItem(props.component(DataComponents.TOOL, MaceItem.createToolProperties()).attributes(MaceItem.createAttributes())), DeityWeaponItem {
    override fun getName(stack: ItemStack): Component = DeityWeapons.name(super.getName(stack), vessel)
    override fun isFoil(stack: ItemStack): Boolean = true
    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) = DeityWeapons.tooltip(vessel, tooltip)
}

/** A real crossbow (Oceans): loads arrows / fireworks and shoots them, supports Quick Charge, Multishot, Piercing. */
class DeityCrossbow(override val vessel: VesselType, props: Item.Properties) : CrossbowItem(props), DeityWeaponItem {
    override fun getName(stack: ItemStack): Component = DeityWeapons.name(super.getName(stack), vessel)
    override fun isFoil(stack: ItemStack): Boolean = true
    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) {
        super.appendHoverText(stack, context, tooltip, flag)
        DeityWeapons.tooltip(vessel, tooltip)
    }
}

/**
 * The spear (Flame): netherite-strength melee with extra reach (WeaponAbilities),.
 */
class DeitySpear(override val vessel: VesselType, props: Item.Properties) :
    SwordItem(Tiers.NETHERITE, props.attributes(SwordItem.createAttributes(Tiers.NETHERITE, 2, -2.6f))), DeityWeaponItem {
    override fun getName(stack: ItemStack): Component = DeityWeapons.name(super.getName(stack), vessel)
    override fun isFoil(stack: ItemStack): Boolean = true
    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) = DeityWeapons.tooltip(vessel, tooltip)
}

/** The orb (Space): a light handheld melee item; its power comes from the weapon abilities. */
class DeityOrb(override val vessel: VesselType, props: Item.Properties) : Item(props.stacksTo(1).attributes(
    ItemAttributeModifiers.builder()
        .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE, net.minecraft.world.entity.ai.attributes.AttributeModifier(BASE_ATTACK_DAMAGE_ID, 4.0, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE), net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
        .add(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED, net.minecraft.world.entity.ai.attributes.AttributeModifier(BASE_ATTACK_SPEED_ID, -2.0, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE), net.minecraft.world.entity.EquipmentSlotGroup.MAINHAND)
        .build()
)), DeityWeaponItem {
    override fun getName(stack: ItemStack): Component = DeityWeapons.name(super.getName(stack), vessel)
    override fun isFoil(stack: ItemStack): Boolean = true
    override fun appendHoverText(stack: ItemStack, context: Item.TooltipContext, tooltip: MutableList<Component>, flag: TooltipFlag) = DeityWeapons.tooltip(vessel, tooltip)
}
