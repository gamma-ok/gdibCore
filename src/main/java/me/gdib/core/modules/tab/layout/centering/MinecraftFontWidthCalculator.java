package me.gdib.core.modules.tab.layout.centering;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;

import javax.imageio.ImageIO;

public final class MinecraftFontWidthCalculator {

	private static final String ASCII_TEXTURE = "/font/ascii.png";
	private static final String GLYPH_SIZES = "/font/glyph_sizes.bin";

	private static final int ASCII_CHARACTER_COUNT = 256;
	private static final int UNICODE_CHARACTER_COUNT = 65536;

	private static final String FORMAT_CODES = "0123456789abcdefklmnor";

	private final float[] asciiWidths = new float[ASCII_CHARACTER_COUNT];

	private final byte[] glyphWidths = new byte[UNICODE_CHARACTER_COUNT];

	public MinecraftFontWidthCalculator() {
		loadAsciiWidths();
		loadGlyphWidths();
	}

	/**
	 * Calculates the visible width of a formatted Minecraft string.
	 *
	 * Supports both '&' and '§' formatting codes.
	 */
	public int getStringWidth(String text) {

		if (text == null || text.isEmpty()) {
			return 0;
		}

		float width = 0.0F;
		boolean bold = false;

		for (int i = 0; i < text.length(); i++) {

			char character = text.charAt(i);

			// Minecraft formatting codes.
			if ((character == '&' || character == '\u00A7') && i + 1 < text.length()) {

				char code = Character.toLowerCase(text.charAt(++i));

				int formatIndex = FORMAT_CODES.indexOf(code);

				if (formatIndex == -1) {
					// Invalid format sequence: ignore the marker.
					continue;
				}

				// Colors and reset clear previous formatting.
				if (formatIndex < 16 || code == 'r') {
					bold = false;
				}

				// Bold.
				if (code == 'l') {
					bold = true;
				}

				continue;
			}

			float characterWidth = getCharacterWidth(character);

			width += characterWidth;

			if (bold && characterWidth > 0.0F) {
				width += 1.0F;
			}
		}

		return (int) width;
	}

	/**
	 * Returns the width of an individual character.
	 */
	private float getCharacterWidth(char character) {

		if (character == ' ') {
			return asciiWidths[32];
		}

		if (character < ASCII_CHARACTER_COUNT) {
			return asciiWidths[character];
		}

		int glyph = glyphWidths[character] & 0xFF;

		if (glyph == 0) {
			return 0.0F;
		}

		int start = glyph >>> 4;
		int end = glyph & 0x0F;

		if (end > 7) {
			end = 15;
			start = 0;
		}

		return ((end - start) / 2) + 1;
	}

	/**
	 * Reads the default ASCII font texture and calculates the width of each
	 * character.
	 */
	private void loadAsciiWidths() {

		try (InputStream input = getClass().getResourceAsStream(ASCII_TEXTURE)) {

			if (input == null) {
				throw new IllegalStateException("Missing Minecraft font resource: " + ASCII_TEXTURE);
			}

			BufferedImage image = ImageIO.read(input);

			if (image == null || image.getWidth() != 128 || image.getHeight() != 128) {

				throw new IllegalStateException("Invalid Minecraft ASCII font texture. " + "Expected a 128x128 image.");
			}

			for (int index = 0; index < ASCII_CHARACTER_COUNT; index++) {

				if (index == 32) {
					asciiWidths[index] = 4.0F;
					continue;
				}

				int column = index % 16;
				int row = index / 16;

				int lastVisibleColumn = -1;

				for (int x = 7; x >= 0; x--) {

					boolean visible = false;

					for (int y = 0; y < 8; y++) {

						int pixel = image.getRGB(column * 8 + x, row * 8 + y);

						int alpha = (pixel >>> 24) & 0xFF;

						if (alpha > 16) {
							visible = true;
							break;
						}
					}

					if (visible) {
						lastVisibleColumn = x;
						break;
					}
				}

				asciiWidths[index] = lastVisibleColumn + 2.0F;
			}

		} catch (IOException exception) {

			throw new IllegalStateException("Could not load Minecraft ASCII font texture.", exception);
		}
	}

	/**
	 * Loads the Unicode glyph width table.
	 */
	private void loadGlyphWidths() {

		try (InputStream input = getClass().getResourceAsStream(GLYPH_SIZES)) {

			if (input == null) {
				throw new IllegalStateException("Missing Minecraft glyph resource: " + GLYPH_SIZES);
			}

			int offset = 0;

			while (offset < glyphWidths.length) {

				int read = input.read(glyphWidths, offset, glyphWidths.length - offset);

				if (read == -1) {
					break;
				}

				offset += read;
			}

			if (offset != UNICODE_CHARACTER_COUNT) {
				throw new IllegalStateException("Invalid glyph_sizes.bin length. Expected " + UNICODE_CHARACTER_COUNT
						+ " bytes, received " + offset + ".");
			}

		} catch (IOException exception) {

			throw new IllegalStateException("Could not load Minecraft glyph sizes.", exception);
		}
	}
}
