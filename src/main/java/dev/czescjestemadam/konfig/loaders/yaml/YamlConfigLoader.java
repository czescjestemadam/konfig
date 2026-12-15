package dev.czescjestemadam.konfig.loaders.yaml;

import dev.czescjestemadam.konfig.Config;
import dev.czescjestemadam.konfig.exceptions.ConfigLoadException;
import dev.czescjestemadam.konfig.exceptions.ConfigLoaderException;
import dev.czescjestemadam.konfig.loaders.AbstractConfigLoader;
import dev.czescjestemadam.konfig.serializer.SerializerMappings;
import org.snakeyaml.engine.v2.api.*;
import org.snakeyaml.engine.v2.comments.CommentLine;
import org.snakeyaml.engine.v2.comments.CommentType;
import org.snakeyaml.engine.v2.common.FlowStyle;
import org.snakeyaml.engine.v2.nodes.MappingNode;
import org.snakeyaml.engine.v2.nodes.Node;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class YamlConfigLoader extends AbstractConfigLoader {
	private static final LoadSettings LOAD_SETTINGS = LoadSettings.builder()
			.setParseComments(true)
			.build();

	private static final DumpSettings DUMP_SETTINGS = DumpSettings.builder()
			.setDefaultFlowStyle(FlowStyle.BLOCK)
			.setIndentWithIndicator(true)
			.setIndent(2)
			.setDumpComments(true)
			.build();

	private final Load loader = new Load(LOAD_SETTINGS);
	private final YamlRepresenter representer = new YamlRepresenter(DUMP_SETTINGS);
	private final Dump dumper = new Dump(DUMP_SETTINGS, representer);

	public YamlConfigLoader(SerializerMappings mappings) {
		super(mappings);
	}

	@Override
	protected void load(Path path, Class<? extends Config> configClass, Config config) {
		final Map<?, ?> data = loadYamlData(path);

		if (!data.isEmpty()) {
			loadData(configClass, config, data);
		}
	}

	@Override
	protected void save(Path path, Class<? extends Config> configClass, Config config) {
		final Map<Object, Object> data = saveData(configClass, config);

		saveYamlData(path, data, getHeaderComments(configClass));
	}

	protected Map<?, ?> loadYamlData(Path path) {
		final Object object;
		try (final Reader reader = Files.newBufferedReader(path)) {
			object = loader.loadFromReader(reader);
		} catch (final NoSuchFileException e) {
			return Map.of();
		} catch (final IOException e) {
			throw new ConfigLoaderException("Config loading failed", e);
		}

		if (object == null) {
			return Map.of();
		}

		if (!(object instanceof Map<?, ?> data)) {
			throw new ConfigLoadException("Loaded YAML data is invalid, expected a mapping at the root of " + path);
		}

		return data;
	}

	protected void saveYamlData(Path path, Object data) {
		saveYamlData(path, data, null);
	}

	protected void saveYamlData(Path path, Object data, String[] headerComments) {
		final Path parent = path.toAbsolutePath().getParent();
		if (parent != null) {
			try {
				Files.createDirectories(parent);
			} catch (final IOException e) {
				throw new ConfigLoaderException("Failed to create parent directory for config", e);
			}
		}

		final Path tempPath = path.resolveSibling(path.getFileName() + ".tmp");
		try {
			try (final YamlOutputStreamWriter writer = new YamlOutputStreamWriter(
					Files.newOutputStream(tempPath),
					StandardCharsets.UTF_8
			)) {
				dumper.dumpNode(representWithHeader(data, headerComments), writer);
			}

			try {
				Files.move(tempPath, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (final AtomicMoveNotSupportedException e) {
				Files.move(tempPath, path, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (final IOException | RuntimeException e) {
			try {
				Files.deleteIfExists(tempPath);
			} catch (final IOException suppressed) {
				e.addSuppressed(suppressed);
			}

			throw new ConfigLoaderException("Failed to save config", e);
		}
	}

	private Node representWithHeader(Object data, String[] headerComments) {
		final Node node = representer.represent(data);
		if (
			headerComments == null ||
				!(node instanceof MappingNode mappingNode) ||
				mappingNode.getValue().isEmpty()
		) {
			return node;
		}

		final Node firstKey = mappingNode.getValue().get(0).getKeyNode();

		final List<CommentLine> comments = new ArrayList<>();
		for (final String comment : headerComments) {
			comments.add(new CommentLine(Optional.empty(), Optional.empty(), comment, CommentType.BLOCK));
		}
		comments.add(new CommentLine(Optional.empty(), Optional.empty(), "", CommentType.BLANK_LINE));
		if (firstKey.getBlockComments() != null) {
			comments.addAll(firstKey.getBlockComments());
		}

		firstKey.setBlockComments(comments);
		return node;
	}
}
