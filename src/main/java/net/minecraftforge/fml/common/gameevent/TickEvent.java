package net.minecraftforge.fml.common.gameevent;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.eventhandler.Event;

public class TickEvent extends Event {
    public enum Type {
        WORLD,
        PLAYER,
        SERVER,
        CLIENT
    }

    public enum Phase {
        START,
        END
    }

    public final Type type;
    public final net.minecraftforge.fml.relauncher.Side side;
    public final Phase phase;

    public TickEvent(Type type, net.minecraftforge.fml.relauncher.Side side, Phase phase) {
        this.type = type;
        this.side = side;
        this.phase = phase;
    }

    public static class ServerTickEvent extends TickEvent {
        public ServerTickEvent(Phase phase) {
            super(Type.SERVER, net.minecraftforge.fml.relauncher.Side.SERVER, phase);
        }
    }

    public static class ClientTickEvent extends TickEvent {
        public ClientTickEvent(Phase phase) {
            super(Type.CLIENT, net.minecraftforge.fml.relauncher.Side.CLIENT, phase);
        }
    }

    public static class WorldTickEvent extends TickEvent {
        public final World world;

        public WorldTickEvent(net.minecraftforge.fml.relauncher.Side side, Phase phase, World world) {
            super(Type.WORLD, side, phase);
            this.world = world;
        }
    }

    public static class PlayerTickEvent extends TickEvent {
        public final EntityPlayer player;

        public PlayerTickEvent(Phase phase, EntityPlayer player) {
            super(Type.PLAYER, net.minecraftforge.fml.relauncher.Side.CLIENT, phase);
            this.player = player;
        }
    }

    public static class RenderTickEvent extends TickEvent {
        public final float renderTickTime;

        public RenderTickEvent(Phase phase, float renderTickTime) {
            super(Type.CLIENT, net.minecraftforge.fml.relauncher.Side.CLIENT, phase);
            this.renderTickTime = renderTickTime;
        }
    }
}
