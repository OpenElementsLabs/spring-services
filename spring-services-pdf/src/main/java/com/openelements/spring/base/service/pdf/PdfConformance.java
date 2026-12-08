package com.openelements.spring.base.service.pdf;

/**
 * PDF/A conformance level of generated documents.
 *
 * <p>Configured with {@code openelements.pdf.conformance}, e.g. {@code pdf-a-2b}.
 */
public enum PdfConformance {
  /** Plain PDF without PDF/A restrictions. Smallest and fastest, but not suitable for archiving. */
  NONE,

  /**
   * PDF/A-2b (ISO 19005-2, level B): guarantees that the document looks the same in the future. Has
   * no requirements on the template structure, so it is the recommended default.
   */
  PDF_A_2B,

  /**
   * PDF/A-3a (ISO 19005-3, level A): like level B, plus a tagged structure for accessibility and
   * the option to embed other files (e.g. the XML of a ZUGFeRD/Factur-X invoice). Templates must
   * use semantic markup ({@code lang}, {@code <title>}, headings, table headers, image {@code alt}
   * text), otherwise the result is not compliant.
   */
  PDF_A_3A;
}
