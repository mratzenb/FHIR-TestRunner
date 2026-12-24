# Container images of the workbench: the executable jar on a Java 25 JRE (ADR-0040, modelled on testrunner-app/Dockerfile).
#
#   mvn -B -DskipTests package                                                # builds target/testrunner-workbench-web-<version>-exec.jar
#   docker build -t workbench testrunner-workbench-web                        # without a validator (target "slim", the default)
#   docker build -t workbench:validator --target validator testrunner-workbench-web   # with the HL7 validator
#   docker run --rm -p 127.0.0.1:8100:8100 -v workbench-workspace:/workspace workbench:validator
#
# The container listens on 0.0.0.0, which the security check of the workbench allows only with workbench.allow-remote and a
# token; the launcher docker/workbench sets both, with a random token that is printed in the log as a link. PUBLISH THE PORT
# ON THE HOST'S LOOPBACK ONLY (127.0.0.1:8100:8100): the workbench speaks plain HTTP and the token is in the link.
#
# The slim image holds the workbench only; a validator is mounted (-v …/validator_cli.jar:/opt/validator/validator_cli.jar
# -e VALIDATOR_JAR=/opt/validator/validator_cli.jar) or every validation is shown as "not validated". The validator image adds a
# pinned validator_cli.jar (VALIDATOR_VERSION, checksum VALIDATOR_SHA256) at /opt/validator.
# Raise the validator together with VALIDATOR_VERSION in .github/workflows/build.yml and in testrunner-app/Dockerfile.
#
# The notices: the CI job that builds the jar copies bom-npm.json (testrunner-workbench-ui/target/classes/META-INF) next to
# target/bom.json; a local build without it has the Java SBOM only.

# the exec jar split into its layers: a new build of the workbench changes only the small application layer
FROM eclipse-temurin:25.0.5.1_2-jre-noble AS layers
WORKDIR /layers
COPY target/testrunner-workbench-web-*-exec.jar workbench.jar
RUN java -Djarmode=tools -jar workbench.jar extract --layers --destination extracted

FROM eclipse-temurin:25.0.5.1_2-jre-noble AS base
LABEL org.opencontainers.image.title="FHIR TestScript Runner Workbench" \
      org.opencontainers.image.description="A web application to explore a FHIR server, author and run FHIR TestScripts (R4, R5)" \
      org.opencontainers.image.source="https://github.com/mratzenb/FHIR-TestRunner" \
      org.opencontainers.image.licenses="MPL-2.0"
# not root; the home and the workspace are writable for any user id (docker run --user), so the FHIR package cache in
# ~/.fhir/packages and the files the workbench writes work whoever the container runs as
RUN groupadd --gid 10001 runner \
    && useradd --uid 10001 --gid runner --home-dir /home/runner --create-home --shell /usr/sbin/nologin runner \
    && mkdir -p /home/runner/.fhir/packages /workspace \
    && chmod 1777 /home/runner /home/runner/.fhir /home/runner/.fhir/packages /workspace
ENV HOME=/home/runner
WORKDIR /app
COPY --from=layers /layers/extracted/dependencies/ ./
COPY --from=layers /layers/extracted/spring-boot-loader/ ./
COPY --from=layers /layers/extracted/snapshot-dependencies/ ./
COPY --from=layers /layers/extracted/application/ ./
COPY --chmod=0755 docker/workbench /usr/local/bin/workbench
# the license of the workbench (MPL 2.0) and of the libraries it delivers, as in the jar (META-INF): /licenses/LICENSE,
# THIRD-PARTY-NOTICES.txt and licenses/ with the texts of the licenses, and the SBOMs of the Java and the front-end libraries
COPY target/classes/META-INF/LICENSE target/classes/META-INF/THIRD-PARTY-NOTICES.txt /licenses/
COPY target/classes/META-INF/licenses/ /licenses/licenses/
COPY target/bom*.json /licenses/
RUN chmod -R a+rX /licenses
USER runner
# the workspace: .workbench/workbench.yml, the suites, drafts and runs/; mount the project folder or a volume here
WORKDIR /workspace
EXPOSE 8100
# any HTTP status line means the server is up (without the token the answer is 401); the image has no curl
HEALTHCHECK --interval=15s --timeout=5s --start-period=30s --retries=3 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/${SERVER_PORT:-8100} && printf 'GET / HTTP/1.0\\r\\nHost: localhost\\r\\n\\r\\n' >&3 && read -r -t 3 status <&3 && [[ $status == HTTP/* ]]"]
# the launcher starts the application through the base image's certificate entry point, see docker/workbench
ENTRYPOINT ["/usr/local/bin/workbench"]

# the workbench and the HL7 validator, for a user who should need nothing else: docker build --target validator
FROM base AS validator
ARG VALIDATOR_VERSION=7.0.2
ARG VALIDATOR_SHA256=e3e50f06b806437821b7aef8189a1b790415cb96c5036e0812ed62981452b377
# a folder that ADD creates gets the mode of --chmod, so create it first; files added from a URL are readable by root
# only, and the validator runs as the user of the container
USER root
RUN mkdir /opt/validator
# says what the jar is and where its source is; the jar is unchanged and carries the licenses of the libraries it bundles
RUN printf '%s\n' \
    "HL7 validator ${VALIDATOR_VERSION} (validator_cli.jar in /opt/validator), Apache License 2.0, text in /opt/validator/LICENSE.txt." \
    "Delivered unchanged. Project: https://github.com/hapifhir/org.hl7.fhir.core, source: https://github.com/hapifhir/org.hl7.fhir.core/tree/${VALIDATOR_VERSION}" \
    "The jar contains libraries of its own; their licenses and notices are in the jar." \
    > /licenses/HL7-VALIDATOR.txt \
    && chmod a+r /licenses/HL7-VALIDATOR.txt
USER runner
ADD --chmod=0644 --checksum=sha256:${VALIDATOR_SHA256} \
    https://github.com/hapifhir/org.hl7.fhir.core/releases/download/${VALIDATOR_VERSION}/validator_cli.jar \
    /opt/validator/validator_cli.jar
# the validator is Apache-2.0 licensed; a binary redistribution has to carry the license text (see also
# /licenses/HL7-VALIDATOR.txt above)
ADD --chmod=0644 https://raw.githubusercontent.com/hapifhir/org.hl7.fhir.core/${VALIDATOR_VERSION}/LICENSE.txt \
    /opt/validator/LICENSE.txt
# workbench.validation.validator-jar: the managed validator of the workbench
ENV WORKBENCH_VALIDATION_VALIDATORJAR=/opt/validator/validator_cli.jar
LABEL org.opencontainers.image.title="FHIR TestScript Runner Workbench with the HL7 validator" \
      org.opencontainers.image.description="A web application to explore a FHIR server, author and run FHIR TestScripts (R4, R5); includes the HL7 validator ${VALIDATOR_VERSION} for profile validation" \
      org.opencontainers.image.licenses="MPL-2.0 AND Apache-2.0" \
      at.hl7.testing.runner.validator.version="${VALIDATOR_VERSION}"

# the default target: the workbench only
FROM base AS slim
