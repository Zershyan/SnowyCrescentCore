package io.zershyan.sccore.example.registry.message_queue;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/**
 * 持久化消息队列演示消息结构。
 */
public record ExampleMessage(String sender, String content, long timestamp) {
    public static final Codec<ExampleMessage> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.fieldOf("sender").forGetter(ExampleMessage::sender),
            Codec.STRING.fieldOf("content").forGetter(ExampleMessage::content),
            Codec.LONG.fieldOf("timestamp").forGetter(ExampleMessage::timestamp)
    ).apply(instance, ExampleMessage::new));
}
