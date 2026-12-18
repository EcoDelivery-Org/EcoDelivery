package pt.ua.tqs.ecodelivery.bdd;

import org.junit.platform.suite.api.ConfigurationParameter;
import org.junit.platform.suite.api.SelectClasspathResource;
import org.junit.platform.suite.api.Suite;

import static io.cucumber.junit.platform.engine.Constants.GLUE_PROPERTY_NAME;

/**
 * Runs every feature in one suite, so that a single {@code cucumber.json} (all features) is produced
 * for the Xray import; one runner per feature would overwrite the report of the previous one.
 */
@Suite
@SuppressWarnings("java:S2187") // the tests are the Cucumber scenarios selected below
@SelectClasspathResource("features")
@ConfigurationParameter(key = GLUE_PROPERTY_NAME, value = "pt.ua.tqs.ecodelivery.bdd")
class CucumberSuiteTest {
}
