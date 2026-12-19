package net.voiddev.vessels.registry

import com.mojang.serialization.Codec
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry
import net.fabricmc.fabric.api.attachment.v1.AttachmentType
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes
import net.minecraft.core.Registry
import net.minecraft.core.particles.SimpleParticleType
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Item
import net.minecraft.world.item.Rarity
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.SoundType
import net.minecraft.world.level.block.state.BlockBehaviour
import net.minecraft.world.level.material.PushReaction
import net.voiddev.vessels.Vessels
import net.voiddev.vessels.item.BlessedWingsItem
import net.voiddev.vessels.item.BloodGemItem
import net.minecraft.world.entity.EquipmentSlotGroup
import net.minecraft.world.entity.ai.attributes.AttributeModifier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.item.component.ItemAttributeModifiers
import net.voiddev.vessels.core.VesselType
import net.voiddev.vessels.item.DeityRerollItem
import net.voiddev.vessels.item.DeityWeaponItem
import net.voiddev.vessels.item.TooltipItem
import net.minecraft.ChatFormatting

fun rl(path: String): ResourceLocation = ResourceLocation.fromNamespaceAndPath(Vessels.ID, path)

/** Tiny holder so call sites keep reading `ModItems.BLOOD_GEM.get()`. */
class Reg<T>(val value: T) {
    fun get(): T = value
}

object ModAttachments {
    /** The vessel id (0 = none). Saved with the player and kept through death. (Other players' vessels reach clients through TagPayload.) */
    val VESSEL: AttachmentType<Int> = AttachmentRegistry.builder<Int>()
        .persistent(Codec.INT)
        .copyOnDeath()
        .initializer { 0 }
        .buildAndRegister(rl("vessel"))

    /** Ids of the skill-tree skills this player has unlocked. */
    val SKILLS: AttachmentType<List<String>> = AttachmentRegistry.builder<List<String>>()
        .persistent(Codec.STRING.listOf())
        .copyOnDeath()
        .initializer { emptyList<String>() }
        .buildAndRegister(rl("skills"))

    /** What each unlocked skill cost when it was bought, as "skillId;itemId;amount", so Refund All returns exactly that. */
    val SKILL_PAID: AttachmentType<List<String>> = AttachmentRegistry.builder<List<String>>()
        .persistent(Codec.STRING.listOf())
        .copyOnDeath()
        .initializer { emptyList<String>() }
        .buildAndRegister(rl("skill_paid"))
}

object ModItems {
    val BLOOD_GEM = Reg(BloodGemItem(Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()))
    val VESSEL = Reg(TooltipItem(Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON)))
    val DEITY_SOUL = Reg(TooltipItem(Item.Properties().stacksTo(16).rarity(Rarity.RARE), ChatFormatting.GOLD))
    val DEITY_REROLL = Reg(DeityRerollItem(Item.Properties().stacksTo(1).rarity(Rarity.EPIC)))

    private fun attrs(damage: Double, speed: Double): ItemAttributeModifiers =
        if (damage <= 0.0) ItemAttributeModifiers.EMPTY
        else ItemAttributeModifiers.builder()
            .add(Attributes.ATTACK_DAMAGE, AttributeModifier(Item.BASE_ATTACK_DAMAGE_ID, damage, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
            .add(Attributes.ATTACK_SPEED, AttributeModifier(Item.BASE_ATTACK_SPEED_ID, speed, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND)
            .build()

    private fun p() = net.voiddev.vessels.item.DeityWeapons.props()

    // Deity weapons: real vanilla item types (sword, axe, mace, crossbow, trident-as-spear, handheld orb).
    val LIGHT_SWORD = Reg<Item>(net.voiddev.vessels.item.DeitySword(VesselType.LIGHT, p()))
    val BLOOD_AXE = Reg<Item>(net.voiddev.vessels.item.DeityAxe(VesselType.BLOOD, p()))
    val EARTH_MACE = Reg<Item>(net.voiddev.vessels.item.DeityMace(VesselType.EARTH, p()))
    val OCEANS_CROSSBOW = Reg<Item>(net.voiddev.vessels.item.DeityCrossbow(VesselType.OCEANS, p().durability(465)))
    val SPACE_ORB = Reg<Item>(net.voiddev.vessels.item.DeityOrb(VesselType.SPACE, p()))
    val FLAME_SPEAR = Reg<Item>(net.voiddev.vessels.item.DeitySpear(VesselType.FLAME, p()))

    val WEAPONS = listOf(LIGHT_SWORD, BLOOD_AXE, EARTH_MACE, OCEANS_CROSSBOW, SPACE_ORB, FLAME_SPEAR)

    val WINGS = Reg(BlessedWingsItem(Item.Properties().stacksTo(1).rarity(Rarity.EPIC).fireResistant()))

    fun register() {
        Registry.register(BuiltInRegistries.ITEM, rl("blessed_wings"), WINGS.get())
        for ((name, w) in listOf(
            "light_sword" to LIGHT_SWORD, "blood_axe" to BLOOD_AXE, "earth_mace" to EARTH_MACE,
            "oceans_crossbow" to OCEANS_CROSSBOW, "space_orb" to SPACE_ORB, "flame_spear" to FLAME_SPEAR,
        )) Registry.register(BuiltInRegistries.ITEM, rl(name), w.get())
        Registry.register(BuiltInRegistries.ITEM, rl("blood_gem"), BLOOD_GEM.get())
        Registry.register(BuiltInRegistries.ITEM, rl("vessel"), VESSEL.get())
        Registry.register(BuiltInRegistries.ITEM, rl("deity_soul"), DEITY_SOUL.get())
        Registry.register(BuiltInRegistries.ITEM, rl("deity_reroll"), DEITY_REROLL.get())
    }
}

object ModBlocks {
    /**
     * The Earth wall. Making it a real block (instead of editing vanilla blocks and policing events)
     * means it cannot be mined, blown up, pushed by pistons or moved by endermen, for free.
     */
    val EARTH_WALL = Reg(
        Block(
            BlockBehaviour.Properties.ofFullCopy(Blocks.PACKED_MUD)
                .strength(-1.0f, 3_600_000.0f)
                .pushReaction(PushReaction.BLOCK)
                .sound(SoundType.PACKED_MUD)
                .noLootTable()
        )
    )

    fun register() {
        Registry.register(BuiltInRegistries.BLOCK, rl("earth_wall"), EARTH_WALL.get())
        // The Earth wall is never held, so it needs no BlockItem.
    }
}

object ModParticles {
    val EMBER: SimpleParticleType = FabricParticleTypes.simple()
    val BLOOD_MOTE: SimpleParticleType = FabricParticleTypes.simple()
    val RADIANCE: SimpleParticleType = FabricParticleTypes.simple()
    val VOID_SPARK: SimpleParticleType = FabricParticleTypes.simple()
    val TIDE: SimpleParticleType = FabricParticleTypes.simple()
    val GLOW: SimpleParticleType = FabricParticleTypes.simple()

    fun register() {
        for ((name, type) in mapOf(
            "ember" to EMBER, "blood_mote" to BLOOD_MOTE, "radiance" to RADIANCE,
            "void_spark" to VOID_SPARK, "tide" to TIDE, "glow" to GLOW,
        )) Registry.register(BuiltInRegistries.PARTICLE_TYPE, rl(name), type)
    }
}
