package com.phasewalk.mixin;

import com.mojang.math.Transformation;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.class)
public interface DisplayAccessor {
	@Invoker("setPosRotInterpolationDuration")
	void phasewalk$setMoveTime(int ticks);

	@Invoker("setTransformationInterpolationDuration")
	void phasewalk$setScaleTime(int ticks);

	@Invoker("setTransformationInterpolationDelay")
	void phasewalk$setScaleDelay(int ticks);

	@Invoker("setTransformation")
	void phasewalk$setTransformation(Transformation transformation);
}
