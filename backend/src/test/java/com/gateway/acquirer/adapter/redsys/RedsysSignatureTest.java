package com.gateway.acquirer.adapter.redsys;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/**
 * Redsys's own example: the same key, order and parameters must give the same signature.
 *
 * @see <a href="https://pagosonline.redsys.es/desarrolladores-inicio/documentacion-operativa/firmar-una-operacion/">Firmar una operación</a>
 */
class RedsysSignatureTest {

	/** Published on that page for everybody's tests. */
	private static final String KEY = "sq7HjrUOBfKmC576ILgskD5srU870gJ7";
	private static final String ORDER = "1234567890";
	private static final String PARAMETERS = "eyJEU19NRVJDSEFOVF9BTU9VTlQiOiI5OTkiLCJEU19NRVJDSEFOVF9PUkRFUiI6IjEyMzQ1Njc4OTAiLCJEU19NRVJDSEFOVF9NRVJDSEFOVENPREUiOiI5OTkwMDg4ODEiLCJEU19NRVJDSEFOVF9DVVJSRU5DWSI6Ijk3OCIsIkRTX01FUkNIQU5UX1RSQU5TQUNUSU9OVFlQRSI6IjAiLCJEU19NRVJDSEFOVF9URVJNSU5BTCI6IjEiLCJEU19NRVJDSEFOVF9NRVJDSEFOVFVSTCI6Imh0dHA6XC9cL3d3dy5wcnVlYmEuY29tXC91cmxOb3RpZmljYWNpb24ucGhwIiwiRFNfTUVSQ0hBTlRfVVJMT0siOiJodHRwOlwvXC93d3cucHJ1ZWJhLmNvbVwvdXJsT0sucGhwIiwiRFNfTUVSQ0hBTlRfVVJMS08iOiJodHRwOlwvXC93d3cucHJ1ZWJhLmNvbVwvdXJsS08ucGhwIn0";
	private static final String SIGNATURE = "Vjo02eSWq249IeZZp3R-ArFnGLhKY0OuzDDlx1BuVtZDC2yhczA7_11uZhsYzLZBCMFAz8u8uzGDX3AErHKmmw";

	private final RedsysSignature signature = new RedsysSignature(KEY);

	@Test
	void givesTheSignatureOfRedsysExample() {
		assertThat(signature.sign(ORDER, PARAMETERS)).isEqualTo(SIGNATURE);
		assertThat(signature.isValid(ORDER, PARAMETERS, SIGNATURE)).isTrue();
	}

	@Test
	void changedParametersOrAnotherOrderAreNotValid() {
		assertThat(signature.isValid(ORDER, PARAMETERS + "A", SIGNATURE)).isFalse();
		assertThat(signature.isValid("1234567891", PARAMETERS, SIGNATURE)).isFalse();
	}

	/** Redsys's rule: a key of twelve characters is completed with four zeros. */
	@Test
	void fillsAShortKeyWithZeros() {
		assertThat(new RedsysSignature("sq7HjrUOBfKm").sign(ORDER, PARAMETERS))
				.isEqualTo(new RedsysSignature("sq7HjrUOBfKm0000").sign(ORDER, PARAMETERS));
	}

	@Test
	void anEmptyKeyStopsTheStart() {
		assertThatThrownBy(() -> new RedsysSignature(""))
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("REDSYS_SECRET_KEY");
	}

}
