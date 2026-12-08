package com.openelements.spring.base.service.pdf;

import java.util.Map;

/**
 * Adds shared data to the model of every PDF template, so callers of {@link PdfService} do not have
 * to pass it each time.
 *
 * <p>To register a contributor, declare it as a Spring bean. All contributor beans are picked up
 * automatically and called before each template is processed:
 *
 * <pre>{@code
 * @Component
 * class CompanyBranding implements TemplateModelContributor {
 *
 *   @Override
 *   public void contribute(Map<String, Object> model) {
 *     model.put("orgName", "OpenElements GmbH");
 *     model.put("footer", "ID.DE123456789");
 *   }
 * }
 * }</pre>
 *
 * <p>The values can then be used in any template, e.g. {@code ${orgName}}.
 */
@FunctionalInterface
public interface TemplateModelContributor {
  /**
   * Adds values to the model of the template that is about to be rendered.
   *
   * @param model the template model to add values to; never {@code null}
   */
  void contribute(Map<String, Object> model);
}
