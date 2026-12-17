package io.github.cmdralph.fabricated.core.mixin;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a bridge getter of Fabricated's in-game mod ({@link MixinNames#BRIDGE_GETTER}) whose field has no setter and
 * which gives a stand-in for the platform's value, not the platform's own object: an object of vanilla's type over the
 * platform's state, true to vanilla's field at each use but not across a change of what it follows (Forge 43's, 47's
 * and 52's particle providers by raw id, a view of Forge's map by id that follows the raw ids). The calls pre-flight
 * takes on the stand-in ({@code RetypedShadows}) read and write the platform's value. A getter without the mark gives
 * the platform's own object, unless it gives a map, a collection, an iterable, an iterator or a stream, which pre-flight
 * takes for a stand-in, marked or not. The in-game mod's mixin declares it; pre-flight reads it where the game class has
 * the bridge ({@link RestoredFields}).
 */
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface StandInBridge {
}
