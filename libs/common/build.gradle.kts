plugins {
    `java-library`
}

dependencies {
    api("com.fasterxml.jackson.core:jackson-databind:2.18.2")
    api("com.fasterxml.jackson.datatype:jackson-datatype-jsr310:2.18.2")
    api("io.grpc:grpc-netty-shaded:1.69.0")
    api("org.slf4j:slf4j-api:2.0.16")
}
