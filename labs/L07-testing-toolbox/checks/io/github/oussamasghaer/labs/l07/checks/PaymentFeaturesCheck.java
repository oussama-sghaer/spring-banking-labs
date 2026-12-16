package io.github.oussamasghaer.labs.l07.checks;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;
import static io.cucumber.junit.platform.engine.Constants.PLUGIN_PROPERTY_NAME;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.IncludeEngines;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

/**
 * Runs the Gherkin scenarios in features/payments with your step definitions (glue: anywhere under
 * io.github.oussamasghaer.labs.l07). An undefined step fails the scenario, so this is red until you
 * write the glue and the service.
 */
@Suite
@IncludeEngines("cucumber")
@SelectClasspathResource("payments")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "io.github.oussamasghaer.labs.l07")
@ConfigurationParameter(key = PLUGIN_PROPERTY_NAME, value = "pretty, summary")
class PaymentFeaturesCheck {
}
