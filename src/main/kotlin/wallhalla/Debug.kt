package wallhalla

import org.slf4j.LoggerFactory

val LOG = LoggerFactory.getLogger("Wallhalla")!!
val DEBUG = System.getProperty("wallhalla.debug") == "true"

// raw data for testing on real servers, ends up in latest.log. start with -Dwallhalla.debug=true
inline fun debug(text: () -> String) {
    if (DEBUG) LOG.info(text())
}
