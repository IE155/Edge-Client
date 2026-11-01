package io.qzz.iie.search;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.ClientLanguage;
import net.minecraft.client.searchtree.FullTextSearchTree;
import net.minecraft.client.searchtree.SearchTree;
import net.minecraft.core.HolderLookup;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Util;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 创造模式物品栏搜索的匹配文本构建。
 *
 * <p>原版 {@code SessionSearchTrees} 只把「当前语言」的 tooltip 文本放进搜索树，
 * 因此换语言就搜不到别的语言的物品名，且不带命名空间的 ID（如 {@code diamond_sword}）
 * 完全搜不到。这里把三类文本一并索引：当前语言 tooltip（保留原版能力）、
 * 英文名、简体中文名，以及注册表 ID 路径。</p>
 *
 * <p>带命名空间的查询（{@code minecraft:diamond_sword}）继续走原版的
 * {@code Identifier} 搜索树，语义不变；这里只补充纯文本匹配，所以不索引完整 ID 字符串，
 * 否则搜索 {@code minecraft} 会命中全部物品。</p>
 */
public final class CreativeSearchSupport {
	private static final Logger LOGGER = LoggerFactory.getLogger("EdgeClient-CreativeSearch");

	// 包内可见，便于逻辑测试直接引用同一个语言代码常量
	static final String ENGLISH = "en_us";
	static final String SIMPLIFIED_CHINESE = "zh_cn";

	/**
	 * 语言表解析很贵（每个语言要读取全部资源包的 lang 文件），按「资源管理器实例 + 语言」缓存。
	 * 资源包重载会换掉资源管理器实例，命中率自然失效。
	 */
	private static volatile CachedLanguages cache;

	private CreativeSearchSupport() {
	}

	/**
	 * 构建多语言搜索树。语言表在客户端线程取出，实际的文本渲染放到后台线程，
	 * 与 {@code SessionSearchTrees} 自己的异步构建方式保持一致。
	 */
	public static CompletableFuture<SearchTree<ItemStack>> buildTree(
		HolderLookup.Provider registries,
		List<ItemStack> itemStacks
	) {
		Minecraft minecraft = Minecraft.getInstance();
		ResourceManager resourceManager = minecraft.getResourceManager();
		String currentLanguage = minecraft.getLanguageManager().getSelected();
		Item.TooltipContext tooltipContext = Item.TooltipContext.of(registries);
		TooltipFlag tooltipFlag = TooltipFlag.Default.NORMAL.asCreative();
		List<ItemStack> contents = List.copyOf(itemStacks);
		return CompletableFuture.supplyAsync(
			() -> createTree(tooltipContext, tooltipFlag, contents, resourceManager, currentLanguage),
			Util.backgroundExecutor()
		);
	}

	/**
	 * 需要额外索引的语言。当前语言已经由 tooltip 覆盖，跳过它可以省掉一次完整解析。
	 */
	static List<String> extraLanguageCodes(String currentLanguage) {
		List<String> codes = new ArrayList<>(2);
		if (!ENGLISH.equals(currentLanguage)) {
			codes.add(ENGLISH);
		}
		if (!SIMPLIFIED_CHINESE.equals(currentLanguage)) {
			codes.add(SIMPLIFIED_CHINESE);
		}
		return List.copyOf(codes);
	}

	private static SearchTree<ItemStack> createTree(
		Item.TooltipContext tooltipContext,
		TooltipFlag tooltipFlag,
		List<ItemStack> contents,
		ResourceManager resourceManager,
		String currentLanguage
	) {
		List<Language> extraLanguages = loadLanguages(resourceManager, currentLanguage);
		return new FullTextSearchTree<>(
			itemStack -> searchTexts(itemStack, tooltipContext, tooltipFlag, extraLanguages),
			itemStack -> itemStack.typeHolder().unwrapKey().map(ResourceKey::identifier).stream(),
			contents
		);
	}

	private static List<Language> loadLanguages(ResourceManager resourceManager, String currentLanguage) {
		List<String> codes = extraLanguageCodes(currentLanguage);
		if (codes.isEmpty()) {
			return List.of();
		}
		CachedLanguages cached = cache;
		if (cached != null && cached.matches(resourceManager, currentLanguage)) {
			return cached.languages();
		}
		try {
			List<Language> loaded = new ArrayList<>(codes.size());
			for (String code : codes) {
				loaded.add(loadLanguage(resourceManager, code));
			}
			List<Language> languages = List.copyOf(loaded);
			cache = new CachedLanguages(resourceManager, currentLanguage, languages);
			return languages;
		} catch (RuntimeException e) {
			// 名称搜索树在界面线程 join()，这里抛异常会直接把创造模式界面弄崩。
			// 语言表缺失时降级为「当前语言 + 物品 ID」，不比原版差，也不缓存失败结果以便下次重试。
			LOGGER.warn("无法加载物品名称语言表 {}，本次仅索引当前语言与物品 ID", codes, e);
			return List.of();
		}
	}

	private static Language loadLanguage(ResourceManager resourceManager, String code) {
		// 与原版语言栈一致：先铺英文，再叠目标语言，缺键时回落英文
		List<String> stack = code.equals(ENGLISH) ? List.of(ENGLISH) : List.of(ENGLISH, code);
		// 中英文都不是从右到左语言，这个参数只影响原版的双向排版
		return ClientLanguage.loadFrom(resourceManager, stack, false);
	}

	private static Stream<String> searchTexts(
		ItemStack itemStack,
		Item.TooltipContext tooltipContext,
		TooltipFlag tooltipFlag,
		List<Language> extraLanguages
	) {
		List<String> texts = new ArrayList<>(4 + extraLanguages.size());
		// 原版行为：当前语言的完整 tooltip 文本
		for (Component line : itemStack.getTooltipLines(tooltipContext, null, tooltipFlag)) {
			addText(texts, line.getString());
		}
		// 其他语言只需要悬停名称，足以支持按中文名/英文名搜索
		if (!extraLanguages.isEmpty()) {
			Component hoverName = itemStack.getHoverName();
			for (Language language : extraLanguages) {
				try {
					addText(texts, ComponentLocalizer.render(hoverName, language));
				} catch (RuntimeException e) {
					// 单条名称渲染失败只影响这一种语言，不能让整个索引构建失败
					LOGGER.debug("无法用 {} 渲染物品名称：{}", language, itemStack, e);
				}
			}
		}
		// 物品 ID 只索引路径，带命名空间的查询仍由原版 Identifier 搜索树处理
		itemStack.typeHolder().unwrapKey()
			.ifPresent(key -> addText(texts, key.identifier().getPath()));
		return texts.stream();
	}

	private static void addText(List<String> texts, String raw) {
		String text = ChatFormatting.stripFormatting(raw);
		if (text == null) {
			return;
		}
		text = text.trim();
		if (!text.isEmpty()) {
			texts.add(text);
		}
	}

	private record CachedLanguages(
		WeakReference<ResourceManager> resourceManager,
		String languageCode,
		List<Language> languages
	) {
		private CachedLanguages(ResourceManager resourceManager, String languageCode, List<Language> languages) {
			this(new WeakReference<>(resourceManager), languageCode, languages);
		}

		private boolean matches(ResourceManager candidate, String code) {
			return this.languageCode.equals(code) && this.resourceManager.get() == candidate;
		}
	}
}
