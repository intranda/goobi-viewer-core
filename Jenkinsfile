def mavenDockerImage    = 'maven:3-eclipse-temurin-21'
def mavenDockerArgs     = '-v $HOME/.m2:/var/maven/.m2:z -v $HOME/.config:/var/maven/.config -v $HOME/.sonar:/var/maven/.sonar -u 1000 -e _JAVA_OPTIONS=-Duser.home=/var/maven -e MAVEN_CONFIG=/var/maven/.m2'
def nodeLabel           = 'controller'
// checkstyle and dependency-check don't need the controller - they run in their own
// workspace off the stashes. Leave empty to let Jenkins pick any docker-capable agent,
// or set a label (e.g. 'docker') to restrict them.
def verifyNodeLabel     = ''
// Registry login for pulling the test index image of the test sidecars (not for pushing the viewer image, see the docker stage).
def testImageRegistryUrl    = 'https://nexus.intranda.com:4443/'
def testImageRegistryCredId = 'jenkins-docker'
// Vulnerability gate of the dependency-check stage:
//   report - findings are only published, the build result is unaffected
//   warn   - a finding with CVSS >= cvssThreshold makes the build UNSTABLE
//   fail   - a finding with CVSS >= cvssThreshold makes the build FAIL
// Do not raise to warn/fail before the NVD data on the agents is kept up to date.
def cvssGate      = 'report'
def cvssThreshold = '7.0'
// Data guards of the dependency-check stage (analysis incomplete, NVD data stale or of unknown age,
// OSS Index analyzer disabled):
//   report - a failed guard only logs a warning, the build result is unaffected
//   warn   - a failed guard makes the build UNSTABLE
def depCheckGuards = 'report'

// Logs a failed data guard of the dependency-check stage, or marks the build UNSTABLE in the warn mode.
def depCheckGuardFailed(String mode, String reason) {
  if (mode == 'warn') {
    unstable(reason)
  } else {
    echo "WARNING: ${reason}"
  }
}

// Hard reset of the current workspace, including the theme submodule.
def resetWorkspace() {
  sh '''#!/bin/bash -xe
    git reset --hard HEAD
    git clean -ffdx
    git submodule foreach --quiet --recursive 'git reset --hard --quiet && git clean -ffdxq'
    git submodule update --init --recursive --force
  '''
}

def isRestart() {
  return currentBuild.getBuildCauses('org.jenkinsci.plugins.pipeline.modeldefinition.causes.RestartDeclarativePipelineCause') as boolean
}

def prepareSharedWorkspace() {
  if (env.SHARED_WORKSPACE_READY != 'true') {
    if (isRestart()) {
      resetWorkspace()
    }
    env.SHARED_WORKSPACE_READY = 'true'
  }
  sh 'git submodule update --init --recursive'
}

// Compose project and test index version of the test sidecars. The node has no Maven, so the version the POM pins is read
// from the POM directly.
def setTestSidecarEnv() {
  env.TEST_DB_PROJECT = "viewer-test-${env.BUILD_TAG}".toLowerCase().replaceAll(/[^a-z0-9_-]/, '-')
  env.TEST_DATA_VERSION = sh(returnStdout: true,
          script: "sed -n 's:.*<test-data.version>\\(.*\\)</test-data.version>.*:\\1:p' pom.xml").trim()
}

def restoreM2() {
  unstash 'm2-goobi-viewer'
  sh 'mkdir -p /var/maven/.m2/repository/io/goobi/viewer && cp -r m2-goobi-viewer/. /var/maven/.m2/repository/io/goobi/viewer/ || true'
}

pipeline {

  agent { label nodeLabel }

  options {
    // Tags: keep only the latest build (Jenkins additionally never discards the last successful/stable build).
    // Branches: keep 90 days of builds, artifacts of the last 5.
    buildDiscarder logRotator(
            numToKeepStr: env.TAG_NAME ? '1' : '',
            daysToKeepStr: env.TAG_NAME ? '' : '90',
            artifactNumToKeepStr: env.TAG_NAME ? '1' : '5',
            artifactDaysToKeepStr: ''
    )
    // Keep the stashes of the latest completed build so any top-level stage can be restarted
    // ("Restart from Stage"). A restarted build copies the stashes of the original one.
    preserveStashes(buildCount: 1)
    disableConcurrentBuilds()
    timeout(time: 60, unit: 'MINUTES')
  }

  environment {
    BUILD_VERSION        = "${env.TAG_NAME ? env.TAG_NAME.replaceFirst('^v', '') : ''}"
    MVN_VERSION_ARGS     = "${env.TAG_NAME ? '-Drevision=' + env.TAG_NAME.replaceFirst('^v', '') + ' -Dchangelist=' : ''}"
    GHCR_IMAGE_BASE      = 'ghcr.io/intranda/goobi-viewer'
    DOCKERHUB_IMAGE_BASE = 'intranda/goobi-viewer'
    HARBOR_IMAGE_BASE    = 'registry.intranda.com/goobi/viewer'
    NEXUS_BASE           = 'intranda-nexus::https://nexus.intranda.com/repository'
  }

  parameters {
    booleanParam(name: 'RUN_SONAR_ANALYSIS', defaultValue: false, description: 'Manually trigger sonar analysis (v* tags and release* branches always do it)')
    booleanParam(name: 'BUILD_DOCKER_IMAGE', defaultValue: false, description: 'Build & push the Docker image (v* tags always do it)')
  }

  stages {

    // ─────────────────────────────────────────────────────────────────────────
    // 1. SETUP
    // ─────────────────────────────────────────────────────────────────────────
    stage('setup') {
      steps {
        script {
          if (env.TAG_NAME?.startsWith('v') && !(env.TAG_NAME ==~ /^v\d{2}\.\d{2}\.\d+$/)) {
            error("Tag '${env.TAG_NAME}' does not match the release format vYY.MM.PATCH (e.g. v26.11.0)")
          }
        }
        resetWorkspace()
        // Snapshot builds use the root pom's ${revision}, which has to follow the same YY.MM.PATCH scheme
        // (e.g. 26.11.0 -> 26.11.0-SNAPSHOT). Tag builds override ${revision} with the tag's version, so only
        // the tag is checked there. The theme is not released on its own and keeps its YY.MM revision.
        sh '''#!/bin/bash -e
          [[ -n $TAG_NAME ]] && exit 0
          revision=$(grep -o -m 1 '<revision>[^<]*</revision>' pom.xml | sed -e 's/<[^>]*>//g')
          if [[ ! $revision =~ ^[0-9]{2}\\.[0-9]{2}\\.[0-9]+$ ]]; then
            echo "ERROR: <revision> '$revision' in pom.xml does not match the version format YY.MM.PATCH (e.g. 26.11.0)"
            exit 1
          fi
          echo "Snapshot version: $revision-SNAPSHOT"
        '''
        script {
          env.SHARED_WORKSPACE_READY = 'true'
          // The test sidecars start up while the build runs; the test stage waits for them. Without the registry login
          // (needed only for the test index image) the pull fails, so the login wraps the start only.
          if (env.BRANCH_NAME != 'master') {
            setTestSidecarEnv()
            docker.withRegistry(testImageRegistryUrl, testImageRegistryCredId) {
              sh "TEST_DB_PORT=0 TEST_SOLR_PORT=0 docker compose -p ${env.TEST_DB_PROJECT} --profile test up -d test-mariadb test-solr"
            }
          }
          echo "TAG=${env.TAG_NAME ?: '-'} BUILD_VERSION=${env.BUILD_VERSION ?: '(pom)'} MVN_VERSION_ARGS=${env.MVN_VERSION_ARGS ?: '-'}"
        }
      }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. BUILD  (skip tests/lint/depcheck; stash output for all later stages)
    // ─────────────────────────────────────────────────────────────────────────
    stage('build') {
      agent {
        docker {
          image mavenDockerImage
          alwaysPull true
          args mavenDockerArgs
          reuseNode true
        }
      }
      steps {
        sh "mvn -f pom.xml clean install -U \$MVN_VERSION_ARGS -DskipTests -Dcheckstyle.skip=true -DskipDependencyCheck=true --no-transfer-progress"
        // Every later stage unstashes what it needs instead of relying on the workspace,
        // so it can be restarted on its own.
        stash name: 'build-output', includes: [
                '**/target/classes/**',
                '**/target/generated-sources/**',
                '**/target/test-classes/**',
                '**/target/*.jar',
                '**/target/*.war',
                '**/target/.flattened-pom.xml',
                '**/target/maven-archiver/**',
                '**/target/maven-status/**',
                '**/target/bom.json',
                '**/target/*-cyclonedx.json',
                '**/target/*-vex.json'
        ].join(',')
        sh 'rm -rf m2-goobi-viewer && cp -r /var/maven/.m2/repository/io/goobi/viewer m2-goobi-viewer || true'
        stash name: 'm2-goobi-viewer', includes: 'm2-goobi-viewer/**', allowEmpty: true
      }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 3. TEST + LINT + DEPENDENCY CHECK
    // ─────────────────────────────────────────────────────────────────────────
    stage('verify') {
      when {
        not { branch 'master' }
      }
      parallel {

        stage('test') {
          // No stage agent: the sidecars (MariaDB and the Solr test index) have to be running on the node before the Maven
          // container starts. The setup stage starts them, this stage waits for them (and starts them after a restart). The
          // Maven container joins the sidecars' network and gets no Docker access.
          steps {
            script {
              // Set by the setup stage, except when the build was restarted from a later stage
              if (!env.TEST_DB_PROJECT) {
                setTestSidecarEnv()
              }
              docker.withRegistry(testImageRegistryUrl, testImageRegistryCredId) {
                sh "TEST_DB_PORT=0 TEST_SOLR_PORT=0 docker compose -p ${env.TEST_DB_PROJECT} --profile test up -d --wait test-mariadb test-solr"
              }
              docker.image(mavenDockerImage).inside("${mavenDockerArgs} --network ${env.TEST_DB_PROJECT}_default") {
                prepareSharedWorkspace()
                restoreM2()
                // The build stage left its output in this workspace; unstashing it again gives every file a new timestamp, and the
                // compiler then compiles all test classes again
                if (isRestart()) {
                  unstash 'build-output'
                }
                sh "mvn -f pom.xml test failsafe:integration-test failsafe:verify \$MVN_VERSION_ARGS -DskipTests=false -DskipJsTests=true -Dmaven.main.skip=true -Dcheckstyle.skip=true -DskipDependencyCheck=true -Dtest.db.host=test-mariadb -Dtest.db.port=3306 -Dtest.solr.url=http://test-solr:8983/solr/current -Dtest.forkCount=4 --no-transfer-progress"
                step([
                        $class           : 'JacocoPublisher',
                        execPattern      : '**/target/jacoco.exec',
                        classPattern     : '**/target/classes/',
                        sourcePattern    : '**/src/main/java',
                        exclusionPattern : '**/*Test.class'
                ])
                sh "mvn -f pom.xml org.jacoco:jacoco-maven-plugin:report \$MVN_VERSION_ARGS -Dmaven.main.skip=true --no-transfer-progress"
              }
            }
          }
          post {
            // Publish JUnit results even when the stage fails, so the findings stay visible.
            always {
              junit testResults: '**/target/surefire-reports/*.xml,**/target/failsafe-reports/*.xml', allowEmptyResults: true
              sh "docker compose -p ${env.TEST_DB_PROJECT} --profile test down -v || true"
            }
            // Test and coverage reports for the sonar stage, so it can be restarted on its own.
            success {
              stash name: 'test-reports', allowEmpty: true, includes: [
                      '**/target/jacoco.exec',
                      '**/target/site/jacoco/**',
                      '**/target/surefire-reports/**',
                      '**/target/failsafe-reports/**'
              ].join(',')
            }
          }
        }

        // checkstyle and dependency-check get their own workspaces (so they don't
        // collide with test's target/ writes during the parallel run) and are NOT
        // pinned to the controller: unlike test they only need the stashes, and each
        // one allocates its own executor. Pinning them to the controller (2 executors)
        // deadlocked as soon as two branches reached this stage together - both builds
        // held a controller executor for their top-level agent and then waited forever
        // for a third one here.
        stage('checkstyle') {
          agent {
            docker {
              image mavenDockerImage
              label verifyNodeLabel
              args mavenDockerArgs
            }
          }
          steps {
            // This stage gets its own workspace, which Jenkins reuses across builds and
            // which the setup stage's clean never reaches. Wipe leftovers (stale target/
            // artifacts, an outdated package-lock.json) first - it has to happen before
            // anything is unstashed, or it would delete the unstashed content again.
            resetWorkspace()
            restoreM2()
            sh "mvn -f pom.xml checkstyle:checkstyle \$MVN_VERSION_ARGS -Dcheckstyle.skip=false --no-transfer-progress"
            recordIssues(
                    enabledForFailure: true, aggregatingResults: false,
                    tools: [checkStyle(pattern: '**/target/checkstyle-result.xml', reportEncoding: 'UTF-8')]
            )
          }
        }

        // JavaScript tests and the OpenAPI lint need Node and npm, not the test sidecars, so they run beside the Java tests.
        stage('js-test') {
          agent {
            docker {
              image mavenDockerImage
              label verifyNodeLabel
              args mavenDockerArgs
            }
          }
          steps {
            // Own workspace, see checkstyle.
            resetWorkspace()
            restoreM2()
            unstash 'build-output'
            // The OpenAPI spec comes from a generator among the test classes; Spectral lints it after Jest
            sh "mvn -f goobi-viewer-core/pom.xml frontend:install-node-and-npm@install-node-and-npm frontend:npm@npm-install exec:java@generate-openapi-spec frontend:npm@npm-test frontend:npm@spectral-openapi \$MVN_VERSION_ARGS -DskipJsTests=false --no-transfer-progress"
          }
          post {
            // Also when the Spectral gate fails the stage, so its findings stay visible
            always {
              junit testResults: '**/target/spectral-openapi-junit.xml,**/target/surefire-reports/TEST-jest-junit.xml', allowEmptyResults: true
            }
            success {
              stash name: 'js-reports', allowEmpty: true, includes: '**/target/jest-coverage/**,**/target/jest-sonar/**'
            }
          }
        }

        stage('dependency-check') {
          agent {
            docker {
              image mavenDockerImage
              label verifyNodeLabel
              args mavenDockerArgs
            }
          }
          steps {
            // Own workspace, see checkstyle.
            resetWorkspace()
            restoreM2()
            unstash 'build-output'
            script {
              if (!(cvssGate in ['report', 'warn', 'fail'])) {
                error("Unknown cvssGate '${cvssGate}' - expected report, warn or fail")
              }
              if (!(depCheckGuards in ['report', 'warn'])) {
                error("Unknown depCheckGuards '${depCheckGuards}' - expected report or warn")
              }
              // The key is read from the environment, never passed as -DnvdApiKey, so it stays out of the log.
              def depCheck = "mvn -f pom.xml verify \$MVN_VERSION_ARGS -Dmaven.main.skip=true -DskipTests -Dcheckstyle.skip=true -DskipDependencyCheck=false -DnvdApiKeyEnvironmentVariable=NVD_API_KEY --no-transfer-progress"
              def depCheckFailed = false
              // OSSINDEX_USER/OSSINDEX_TOKEN activate the ossindex-credentials profile of the parent pom.
              withCredentials([
                      string(credentialsId: 'nvd-api-key', variable: 'NVD_API_KEY'),
                      usernamePassword(credentialsId: 'OssindexSonatypeToken', usernameVariable: 'OSSINDEX_USER', passwordVariable: 'OSSINDEX_TOKEN')
              ]) {
                // First run without threshold, so every module writes its report: when the core
                // breaches the gate, Maven skips the connector, which depends on it.
                // Its output is also kept in a file for the OSS Index check below.
                // Without a threshold this run only fails for infrastructure reasons (typically an NVD
                // outage while an agent without local data downloads the full database), so outside
                // the fail gate it marks the build UNSTABLE instead of blocking deploy and release.
                def firstRun
                try {
                  firstRun = sh(returnStatus: true, script: """#!/bin/bash
                    set -o pipefail
                    ${depCheck} 2>&1 | tee dependency-check-run.log
                  """)
                } finally {
                  dependencyCheckPublisher pattern: '**/target/dependency-check-report.xml'
                }
                if (firstRun != 0) {
                  depCheckFailed = true
                  def reason = 'dependency-check could not complete (e.g. NVD unreachable) - this build has no vulnerability results'
                  if (cvssGate == 'fail') {
                    error(reason)
                  }
                  depCheckGuardFailed(depCheckGuards, reason)
                }
                // Second run applies the threshold; it repeats the analysis on the cached data.
                if (depCheckFailed) {
                  echo 'Skipping the threshold run and the data checks: the analysis did not complete'
                } else if (cvssGate == 'warn') {
                  catchError(buildResult: 'UNSTABLE', stageResult: 'UNSTABLE') {
                    sh "${depCheck} -DfailBuildOnCVSS=${cvssThreshold}"
                  }
                } else if (cvssGate == 'fail') {
                  sh "${depCheck} -DfailBuildOnCVSS=${cvssThreshold}"
                }
              }
              if (depCheckFailed) {
                return
              }
              // Freshness guard, independent of cvssGate: results on stale NVD data are not trustworthy.
              // "Last Modified" is the newest NVD change in the local data; "Last Checked" only
              // records the last update attempt. Exit 2: older than 7 days, exit 3: no readable timestamp.
              def nvdAge = sh(returnStatus: true, script: '''#!/bin/bash
                reports=$(find . -path '*/target/dependency-check-report.xml')
                if [ -z "$reports" ]; then echo "No dependency-check report found"; exit 3; fi
                now=$(date +%s)
                rc=0
                for report in $reports; do
                  ts=$(grep -A1 '<name>NVD API Last Modified</name>' "$report" | sed -n 's:.*<timestamp>\\(.*\\)</timestamp>.*:\\1:p')
                  if [ -z "$ts" ] || ! t=$(date -d "$ts" +%s 2>/dev/null); then
                    echo "$report: no readable NVD timestamp"; exit 3
                  fi
                  age=$(( (now - t) / 86400 ))
                  echo "$report: NVD data $age day(s) old ($ts)"
                  if [ "$age" -gt 7 ]; then rc=2; fi
                done
                exit $rc
              ''')
              if (nvdAge == 2) {
                depCheckGuardFailed(depCheckGuards, 'NVD database older than 7 days - vulnerability results are not trustworthy')
              } else if (nvdAge != 0) {
                depCheckGuardFailed(depCheckGuards, 'No readable NVD timestamp in the dependency-check reports - data age unknown')
              }
              // OSS Index errors only log a warning (see the ossindex-credentials profile), so a rejected or
              // expired token would silently drop most findings. The analyzer reports being switched off as
              // "... disabled due to missing credentials" or "... invalid credentials, disabling the analyzer".
              def ossIndex = sh(returnStatus: true, script: '''#!/bin/bash
                if [ ! -f dependency-check-run.log ]; then echo "No dependency-check output to check"; exit 3; fi
                if grep -E 'OSS Index.*disabl|\\(Sonatype OSS Index Analyzer\\)' dependency-check-run.log; then exit 2; fi
                exit 0
              ''')
              if (ossIndex != 0) {
                depCheckGuardFailed(depCheckGuards, 'Sonatype OSS Index analyzer was disabled or failed - its findings are missing from the report')
              }
            }
          }
        }

      }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. SONAR  (v* tags, release* branches, or manual trigger)
    // ─────────────────────────────────────────────────────────────────────────
    stage('sonar') {
      when {
        beforeAgent true
        anyOf {
          tag 'v*'
          branch 'release*'
          branch 'sonar*'
          expression { return params.RUN_SONAR_ANALYSIS }
        }
      }
      agent {
        docker {
          image mavenDockerImage
          args mavenDockerArgs
          reuseNode true
        }
      }
      steps {
        prepareSharedWorkspace()
        restoreM2()
        unstash 'build-output'
        unstash 'test-reports'
        unstash 'js-reports'
        withCredentials([string(credentialsId: 'jenkins-sonarcloud', variable: 'TOKEN')]) {
          sh "mvn -f goobi-viewer-core/pom.xml sonar:sonar \$MVN_VERSION_ARGS -Dsonar.token=\$TOKEN -Dmaven.main.skip=true --no-transfer-progress"
          sh "mvn -f goobi-viewer-connector/pom.xml sonar:sonar \$MVN_VERSION_ARGS -Dsonar.token=\$TOKEN -Dmaven.main.skip=true --no-transfer-progress"
        }
      }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. DEPLOY  (develop and v* tags only; pin ${revision}/dev-SNAPSHOT in
    //            deployed poms on tag builds)
    // ─────────────────────────────────────────────────────────────────────────
    stage('deploy') {
      when {
        beforeAgent true
        anyOf {
          branch 'develop'
          tag 'v*'
        }
      }
      agent {
        docker {
          image mavenDockerImage
          args mavenDockerArgs
          reuseNode true
        }
      }
      steps {
        prepareSharedWorkspace()
        restoreM2()
        unstash 'build-output'
        script {
          if (env.TAG_NAME) {
            sh '''#!/bin/bash -xe
              find . -name 'pom.xml' -not -path '*/target/*' -not -path '*/node_modules/*' \
                | xargs sed -i \
                  -e 's/\\${revision}/'"${BUILD_VERSION}"'/g' \
                  -e 's/dev-SNAPSHOT/'"${BUILD_VERSION}"'/g'
            '''
          }
        }
        sh '''#!/bin/bash -xe
          ALT_REPO="-DaltDeploymentRepository=${NEXUS_BASE}/${NEXUS_PUBLIC_REPO}-releases -DaltSnapshotDeploymentRepository=${NEXUS_BASE}/${NEXUS_PUBLIC_REPO}-snapshots"
          # mvn deploy runs the lifecycle again. sbom.reuse makes it publish the SBOM and VEX of the build stage
          # (restored with build-output) instead of building new ones with new serial numbers, so Nexus holds
          # the same documents as the archive; cyclonedx.skip only saves time.
          ARGS="$MVN_VERSION_ARGS -Dmaven.main.skip=true -DskipTests -Dcheckstyle.skip=true -DskipDependencyCheck=true -Dsbom.reuse=true -Dcyclonedx.skip=true -U $ALT_REPO --no-transfer-progress"
          mvn -f pom.xml -N deploy $ARGS
          mvn -f goobi-viewer-config/pom.xml deploy $ARGS
          mvn -f goobi-viewer-core/pom.xml deploy $ARGS
          mvn -f goobi-viewer-connector/pom.xml deploy $ARGS
        '''
      }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 6. DOCKER  (v* tags or manual trigger; reuses the build output, build=false;
    //            restartable on its own via "Restart from Stage" to pick up base
    //            image updates)
    // ─────────────────────────────────────────────────────────────────────────
    stage('docker') {
      when {
        beforeAgent true
        anyOf {
          expression { return params.BUILD_DOCKER_IMAGE }
          tag 'v*'
        }
      }
      steps {
        prepareSharedWorkspace()
        unstash 'build-output'
        withCredentials([
                usernamePassword(
                        credentialsId: 'jenkins-github-container-registry',
                        usernameVariable: 'GHCR_USER',
                        passwordVariable: 'GHCR_PASS'
                ),
                usernamePassword(
                        credentialsId: '0b13af35-a2fb-41f7-8ec7-01eaddcbe99d',
                        usernameVariable: 'DOCKERHUB_USER',
                        passwordVariable: 'DOCKERHUB_PASS'
                ),
                usernamePassword(
                        credentialsId: 'intranda-registry',
                        usernameVariable: 'HARBOR_USER',
                        passwordVariable: 'HARBOR_PASS'
                )
        ]) {
          sh '''#!/bin/bash -xe
            # Never push an image for a commit that is no longer the head of its branch, e.g. when an
            # older build is restarted after newer commits were built. Tags are not affected.
            if [[ -z $TAG_NAME ]]; then
              remote_head=$(git ls-remote origin "refs/heads/$BRANCH_NAME" | cut -f1)
              local_head=$(git rev-parse HEAD)
              if [[ -n $remote_head && $remote_head != "$local_head" ]]; then
                echo "Build commit $local_head was superseded by $remote_head on $BRANCH_NAME, skipping image push."
                exit 0
              fi
            fi

            # Image names (tags without registry) and the registries they are pushed to.
            names=()
            platforms=linux/amd64,linux/arm64/v8
            if [[ -n $TAG_NAME ]]; then
              registries=("$GHCR_IMAGE_BASE" "$DOCKERHUB_IMAGE_BASE" "$HARBOR_IMAGE_BASE")
              names+=("$TAG_NAME")

              # Rolling tags: the highest patch of a month also gets vYY.MM, the highest release overall
              # also gets latest. Computed at build time, so restarting an older patch build doesn't
              # move them. --force/--prune-tags pick up moved and deleted tags.
              git fetch --quiet --force --prune --prune-tags --tags origin || true
              month=${TAG_NAME%.*}
              mapfile -t release_tags < <(git tag -l 'v*' | grep -E '^v[0-9]{2}\\.[0-9]{2}(\\.[0-9]+)?$' | sort -V)
              highest=${release_tags[-1]}
              highest_in_month=$(printf '%s\\n' "${release_tags[@]}" | grep -F "$month." | tail -n 1)
              echo "Current tag: $TAG_NAME, highest of $month: $highest_in_month, highest overall: $highest"
              if [[ $highest_in_month == "$TAG_NAME" ]]; then
                names+=("$month")
              fi
              if [[ $highest == "$TAG_NAME" ]]; then
                names+=(latest)
              fi
            else
              # Rolling :dev tag plus an immutable :dev-<short-sha> tag for the commit
              registries=("$HARBOR_IMAGE_BASE")
              names+=(dev "dev-$(git rev-parse --short=7 HEAD)")
            fi

            tags=()
            for registry in "${registries[@]}"; do
              for name in "${names[@]}"; do
                tags+=(-t "$registry:$name")
              done
            done

            docker_login() {
              echo "$3" | docker login "$1" -u "$2" --password-stdin
            }
            docker_login ghcr.io               "$GHCR_USER"      "$GHCR_PASS"
            docker_login docker.io             "$DOCKERHUB_USER" "$DOCKERHUB_PASS"
            docker_login registry.intranda.com "$HARBOR_USER"    "$HARBOR_PASS"

            docker buildx create --name multiarch-builder --use || docker buildx use multiarch-builder
            docker buildx inspect --bootstrap

            # --pull and no registry cache: every build (and every restart of this stage) picks up
            # the current base images and OS package updates.
            docker buildx build --pull --build-arg build=false \
              --platform "$platforms" \
              "${tags[@]}" \
              --push .
          '''
        }
      }
    }

  }

  post {
    always {
      // The test sidecars start in the setup stage, so a build that fails before the test stage still has to remove them
      script {
        if (env.TEST_DB_PROJECT) {
          sh "docker compose -p ${env.TEST_DB_PROJECT} --profile test down -v || true"
        }
      }
      // The released test data never changes, so it stays cached between builds
      sh 'find $HOME/.m2/repository/io/goobi/viewer -mindepth 1 -maxdepth 1 ! -name viewer-test-data -exec rm -rf {} + || true'
      // Archive from the stash instead of inside the build stage: a build restarted from a later
      // stage skips the build stage and would otherwise end up without artifacts, while the build
      // discarder removes the original build (tags keep only the latest one).
      // Keep the main built targets (config/core/connector jars + theme-reference war) and the
      // SBOMs; the attached test/javadoc/sources jars are still deployed to Nexus, but not archived here.
      script {
        if (currentBuild.resultIsBetterOrEqualTo('UNSTABLE')) {
          unstash 'build-output'
          archiveArtifacts(
                  artifacts: '**/target/*.jar, **/target/*.war, **/target/bom.json, **/target/*-cyclonedx.json, **/target/*-vex.json, goobi-viewer-core/src/main/sbom/bom-npm.cdx.json',
                  excludes: '**/target/*-tests.jar, **/target/*-javadoc.jar, **/target/*-sources.jar',
                  fingerprint: true,
                  allowEmptyArchive: true
          )
        }
      }
    }
    changed {
      emailext(
              subject: '${DEFAULT_SUBJECT}',
              body: '${DEFAULT_CONTENT}',
              recipientProviders: [requestor(), culprits()],
              attachLog: true
      )
    }
    failure {
      emailext(
              subject: '${DEFAULT_SUBJECT}',
              body: '${DEFAULT_CONTENT}',
              recipientProviders: [requestor(), culprits()],
              attachLog: true
      )
    }
    cleanup {
      cleanWs(deleteDirs: true, disableDeferredWipeout: true, notFailBuild: true, cleanWhenFailure: false)
    }
  }
}
/* vim: set ts=2 sw=2 tw=120 et :*/
