package appeng.menu.me.crafting;

import net.minecraft.network.FriendlyByteBuf;

import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.PatternOptimizer;

public record PatternOptimizerEntry(GenericStack output, long times, int maxShift, boolean returnsInput) {

    public int getShift(long maxSteps) {
        return PatternOptimizer.computeShift(times, maxSteps, maxShift);
    }

    public long stepsAfter(int shift) {
        return PatternOptimizer.getSteps(times, shift);
    }

    public void write(FriendlyByteBuf buffer) {
        GenericStack.writeBuffer(output, buffer);
        buffer.writeVarLong(times);
        buffer.writeVarInt(maxShift);
        buffer.writeBoolean(returnsInput);
    }

    public static PatternOptimizerEntry read(FriendlyByteBuf buffer) {
        var output = GenericStack.readBuffer(buffer);
        long times = buffer.readVarLong();
        int maxShift = buffer.readVarInt();
        boolean returnsInput = buffer.readBoolean();
        return new PatternOptimizerEntry(output, times, maxShift, returnsInput);
    }
}
