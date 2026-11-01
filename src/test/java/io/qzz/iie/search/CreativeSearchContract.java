package io.qzz.iie.search;

import java.util.List;
import java.util.Map;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;

/**
 * 创造模式多语言搜索的纯逻辑验证。
 *
 * <p>搜索树的构建依赖资源管理器和注册表，只能在游戏里验证；这里覆盖两块可以脱离
 * Minecraft 状态验证的逻辑：翻译模板填充，以及用指定语言渲染物品名称。</p>
 */
public final class CreativeSearchContract {
	private CreativeSearchContract() {
	}

	public static void verify() {
		messageTemplateFillsArguments();
		messageTemplateRejectsBrokenTemplates();
		componentLocalizerRendersAnotherLanguage();
		componentLocalizerKeepsNonTranslatableText();
		extraLanguagesSkipTheActiveLanguage();
	}

	private static void messageTemplateFillsArguments() {
		expectEqual("Diamond Sword", MessageTemplate.format("%s", index -> "Diamond Sword"));
		expectEqual(
			"II Speed",
			MessageTemplate.format("%2$s %1$s", index -> index == 0 ? "Speed" : "II")
		);
		expectEqual("100%", MessageTemplate.format("%s%%", index -> "100"));
		expectEqual(
			"a-b-c",
			MessageTemplate.format("%s-%s-%s", index -> List.of("a", "b", "c").get(index))
		);
	}

	private static void messageTemplateRejectsBrokenTemplates() {
		// 不支持的转换符、孤立百分号和越界参数都必须抛出，让调用方回退到原始模板文本
		expectThrows("unsupported conversion", () -> MessageTemplate.format("%d", index -> "x"));
		expectThrows("dangling percent", () -> MessageTemplate.format("abc%", index -> "x"));
		expectThrows("zero index", () -> MessageTemplate.format("%0$s", index -> "x"));
		expectThrows(
			"missing argument",
			() -> MessageTemplate.format("%s %s", index -> {
				if (index > 0) {
					throw new IllegalArgumentException("index " + index);
				}
				return "only-one";
			})
		);
	}

	private static void componentLocalizerRendersAnotherLanguage() {
		// 药水名称是「可翻译文本 + 参数里再嵌可翻译文本」的结构，必须能递归渲染
		Component potion = Component.translatable(
			"potion.withAmplifier",
			Component.translatable("effect.test"),
			Component.translatable("potion.potency.2")
		);
		expectEqual("速度 II", ComponentLocalizer.render(potion, chinese()));
		expectEqual("Speed II", ComponentLocalizer.render(potion, english()));
	}

	private static void componentLocalizerKeepsNonTranslatableText() {
		Component mixed = Component.literal("[").append(Component.translatable("item.test.name"));
		expectEqual("[测试物品", ComponentLocalizer.render(mixed, chinese()));
		// 语言表里没有的键回落为键本身，与原版行为一致
		expectEqual("missing.key", ComponentLocalizer.render(Component.translatable("missing.key"), chinese()));
	}

	private static void extraLanguagesSkipTheActiveLanguage() {
		// 当前语言已经由原版 tooltip 覆盖，只需额外索引另一种语言
		expectEqual(List.of(CreativeSearchSupport.ENGLISH), CreativeSearchSupport.extraLanguageCodes("zh_cn"));
		expectEqual(
			List.of(CreativeSearchSupport.SIMPLIFIED_CHINESE),
			CreativeSearchSupport.extraLanguageCodes("en_us")
		);
		expectEqual(
			List.of(CreativeSearchSupport.ENGLISH, CreativeSearchSupport.SIMPLIFIED_CHINESE),
			CreativeSearchSupport.extraLanguageCodes("ja_jp")
		);
	}

	private static Language chinese() {
		return fakeLanguage(Map.of(
			"potion.withAmplifier", "%s %s",
			"potion.potency.2", "II",
			"effect.test", "速度",
			"item.test.name", "测试物品"
		));
	}

	private static Language english() {
		return fakeLanguage(Map.of(
			"potion.withAmplifier", "%s %s",
			"potion.potency.2", "II",
			"effect.test", "Speed",
			"item.test.name", "Test Item"
		));
	}

	private static Language fakeLanguage(Map<String, String> translations) {
		return new Language() {
			@Override
			public String getOrDefault(String elementId, String defaultValue) {
				String value = translations.get(elementId);
				return value != null ? value : defaultValue;
			}

			@Override
			public boolean has(String elementId) {
				return translations.containsKey(elementId);
			}

			@Override
			public boolean isDefaultRightToLeft() {
				return false;
			}

			@Override
			public FormattedCharSequence getVisualOrder(FormattedText logicalOrderText) {
				throw new UnsupportedOperationException("测试不需要排版输出");
			}
		};
	}

	private static void expectEqual(Object expected, Object actual) {
		if (!expected.equals(actual)) {
			throw new AssertionError("期望 " + expected + "，实际 " + actual);
		}
	}

	private static void expectThrows(String description, Runnable action) {
		try {
			action.run();
		} catch (IllegalArgumentException expected) {
			return;
		}
		throw new AssertionError("应当抛出 IllegalArgumentException：" + description);
	}
}
