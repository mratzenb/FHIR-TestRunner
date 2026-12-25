# The workbench demo image (ADR-0040): the workbench with the HL7 validator, and a workspace of the HL7 Austria AT Core
# TestScripts, profiles and example instances (the repository's testdata/) that is copied into an empty /workspace at the first
# start. The product images know no Implementation Guide (ADR-0028); this one is the demo's. It also holds the FHIR packages the
# validator needs for R4 and R5 and for the IGs the workspace names, so the demo runs without the internet. The build needs it.
#
#   docker build -f workbench-demo/Dockerfile -t workbench-demo .                  # build context: the repository root
#   docker build -f workbench-demo/Dockerfile --build-arg WORKBENCH_IMAGE=workbench:validator -t workbench-demo .
#
# It is published as ghcr.io/<owner>/fhir-testrunner-workbench-demo, built FROM the validator image of the same build, so a demo
# never runs another workbench than the product. workbench-demo/docker-compose.yml runs it with HAPI FHIR R4 and R5.
ARG WORKBENCH_IMAGE=ghcr.io/mratzenb/fhir-testrunner-workbench:edge-validator

# the FHIR packages: a package is the same on every platform, so this stage runs on the one that builds. Only the workspace file
# goes in, so a changed TestScript or fixture does not download them again. The second run has no network: it fails the build if a
# package is missing.
FROM --platform=$BUILDPLATFORM ${WORKBENCH_IMAGE} AS packages
COPY --chmod=0755 workbench-demo/docker/fill-package-cache /usr/local/bin/
COPY --chmod=0644 workbench-demo/workspace/.workbench/workbench.yml /tmp/workbench.yml
RUN fill-package-cache /tmp/workbench.yml
RUN --network=none fill-package-cache /tmp/workbench.yml

FROM ${WORKBENCH_IMAGE}

LABEL org.opencontainers.image.title="FHIR TestScript Runner Workbench demo" \
      org.opencontainers.image.description="The workbench with the HL7 validator, its FHIR packages and the HL7 Austria AT Core TestScripts; for docker compose with HAPI FHIR R4 and R5" \
      org.opencontainers.image.source="https://github.com/mratzenb/FHIR-TestRunner" \
      org.opencontainers.image.licenses="MPL-2.0 AND Apache-2.0"

# before the seed, which changes more often; writable for any user id, as the folder is in the workbench image
COPY --from=packages --chown=runner:runner /home/runner/.fhir/packages/ /home/runner/.fhir/packages/

# the seed has the folders the workspace file names: testdata/r4, testdata/r5, the exercise workbench-demo/first-failure and the
# empty suite workbench-demo/workshop-r4
COPY testdata/r4/ /opt/demo/workspace/testdata/r4/
COPY testdata/r5/ /opt/demo/workspace/testdata/r5/
COPY workbench-demo/first-failure/ /opt/demo/workspace/workbench-demo/first-failure/
COPY workbench-demo/workshop-r4/ /opt/demo/workspace/workbench-demo/workshop-r4/
# .workbench/workbench.yml with the addresses of docker compose (http://hapi:8080/fhir, http://hapi-r5:8080/fhir)
COPY workbench-demo/workspace/ /opt/demo/workspace/
# pack-at-core, the packer of the compose file's first service, and fill-package-cache
COPY --chmod=0755 workbench-demo/docker/ /usr/local/bin/
USER root
RUN chmod -R a+rX /opt/demo
USER runner

# the launcher (docker/workbench of the workbench image) fills an empty /workspace from this folder once
ENV WORKBENCH_SEED=/opt/demo/workspace
