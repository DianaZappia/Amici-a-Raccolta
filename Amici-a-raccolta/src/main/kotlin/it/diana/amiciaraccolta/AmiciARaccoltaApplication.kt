package it.diana.amiciaraccolta

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.context.properties.ConfigurationPropertiesScan
import org.springframework.boot.runApplication

@SpringBootApplication
@ConfigurationPropertiesScan
class AmiciARaccoltaApplication

fun main(args: Array<String>) {
    runApplication<AmiciARaccoltaApplication>(*args)
}
