# The workbench demo image (ADR-0040): the workbench with the HL7 validator, and a workspace of the HL7 Austria AT Core
# TestScripts, profiles and example instances (the repository's testdata/) that is copied into an empty /workspace at the first
# start. The product images know no Implementation Guide (ADR-0028); this one is the demo's.
#
#   docker build -f workbench-demo/Dockerfile -t workbench-demo .                  # build context: the repository root
#   docker build -f workbench-demo/Dockerfile --build-arg WORKBENCH_IMAGE=workbench:validator -t workbench-demo .
#
# It is published as ghcr.io/<owner>/fhir-testrunner-workbench-demo, built FROM the validator image of the same build, so a demo
# never runs another workbench than the product. workbench-demo/docker-compose.yml runs it with HAPI FHIR R4 and R5.
ARG WORKBENCH_IMAGE=ghcr.io/mratzenb/fhir-testrunner-workbench:edge-validator
FROM ${WORKBENCH_IMAGE}

LABEL org.opencontainers.image.title="FHIR TestScript Runner Workbench demo" \
      org.opencontainers.image.description="The workbench with the HL7 validator and the HL7 Austria AT Core TestScripts; for docker compose with HAPI FHIR R4 and R5" \
      org.opencontainers.image.source="https://github.com/mratzenb/FHIR-TestRunner" \
      org.opencontainers.image.licenses="MPL-2.0 AND Apache-2.0"

# the seed has the folders the workspace file names: testdata/r4, testdata/r5, the exercise workbench-demo/first-failure and the
# empty suite workbench-demo/workshop-r4
COPY testdata/r4/ /opt/demo/workspace/testdata/r4/
COPY testdata/r5/ /opt/demo/workspace/testdata/r5/
COPY workbench-demo/first-failure/ /opt/demo/workspace/workbench-demo/first-failure/
COPY workbench-demo/workshop-r4/ /opt/demo/workspace/workbench-demo/workshop-r4/
# .workbench/workbench.yml with the addresses of docker compose (http://hapi:8080/fhir, http://hapi-r5:8080/fhir)
COPY workbench-demo/workspace/ /opt/demo/workspace/
# pack-at-core, the packer of the compose file's first service
COPY --chmod=0755 workbench-demo/docker/ /usr/local/bin/
USER root
RUN chmod -R a+rX /opt/demo
USER runner

# the launcher (docker/workbench of the workbench image) fills an empty /workspace from this folder once
ENV WORKBENCH_SEED=/opt/demo/workspace
