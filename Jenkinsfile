pipeline {
    agent any

    options {
        timestamps()
        disableConcurrentBuilds()
        skipDefaultCheckout(true)
    }

    environment {
        IMAGE_REGISTRY = 'ghcr.io'
        IMAGE_NAME = 'ghcr.io/rizkysiregar/narrativ-service'
        IMAGE_PLATFORM = 'linux/amd64'
        GITOPS_REPOSITORY = 'https://github.com/rizkysiregar/homelabs-gitops.git'
        GITOPS_BRANCH = 'main'
        GITOPS_MANIFEST = 'apps/narrativ-dev/kustomization.yaml'
        MAVEN_IMAGE = 'maven:3.9-eclipse-temurin-25'
        YQ_IMAGE = 'mikefarah/yq:4.45.4'
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
                script {
                    env.IMAGE_TAG = sh(
                        script: 'git rev-parse --short=12 HEAD',
                        returnStdout: true
                    ).trim()
                }
                echo "Preparing image ${IMAGE_NAME}:${IMAGE_TAG}"
            }
        }

        stage('Test') {
            steps {
                sh '''
                    # the build container is thrown away (--rm), so a repository inside it is downloaded again on every
                    # build. JENKINS_HOME is shared with it through --volumes-from, so the cache lives there and stays.
                    MAVEN_REPO="${JENKINS_HOME:-/tmp}/.m2/repository"
                    # The repository tests start a PostgreSQL container (Testcontainers) through the Docker socket this
                    # container gets with --volumes-from. That container runs on the host, next to this one, so from in here
                    # it is reached at the host and not at localhost: --add-host gives the host a name and
                    # TESTCONTAINERS_HOST_OVERRIDE tells Testcontainers to use it. Its containers have random names and
                    # ports, and only those of the build itself are removed afterwards. To turn these tests off, add
                    # -Dnarrativ.docker-tests=false to the mvn command.
                    docker run --rm \\
                      --user "$(id -u):$(id -g)" \\
                      --volumes-from "${JENKINS_CONTAINER_ID:-$HOSTNAME}" \\
                      --add-host=host.docker.internal:host-gateway \\
                      --env TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \\
                      --workdir "$WORKSPACE" \\
                      "$MAVEN_IMAGE" \\
                      mvn -B -ntp -Dmaven.repo.local="$MAVEN_REPO" clean test
                '''
            }
        }

        stage('Package') {
            steps {
                sh '''
                    MAVEN_REPO="${JENKINS_HOME:-/tmp}/.m2/repository"
                    docker run --rm \\
                      --user "$(id -u):$(id -g)" \\
                      --volumes-from "${JENKINS_CONTAINER_ID:-$HOSTNAME}" \\
                      --workdir "$WORKSPACE" \\
                      "$MAVEN_IMAGE" \\
                      mvn -B -ntp -Dmaven.repo.local="$MAVEN_REPO" package -DskipTests
                '''
            }
        }

        stage('Build and Push Image') {
            steps {
                withCredentials([
                    usernamePassword(
                        credentialsId: 'github-all-repo-pat',
                        usernameVariable: 'REGISTRY_USERNAME',
                        passwordVariable: 'REGISTRY_PASSWORD'
                    )
                ]) {
                    sh '''
                        set +x
                        printf '%s' "$REGISTRY_PASSWORD" | docker login "$IMAGE_REGISTRY" \\
                          --username "$REGISTRY_USERNAME" \\
                          --password-stdin
                        set -x

                        docker build \\
                          --platform "$IMAGE_PLATFORM" \\
                          --tag "$IMAGE_NAME:$IMAGE_TAG" \\
                          .
                        docker push "$IMAGE_NAME:$IMAGE_TAG"
                        docker logout "$IMAGE_REGISTRY" || true
                    '''
                }
            }
        }

        stage('Update GitOps Image Tag') {
            steps {
                dir('gitops') {
                    deleteDir()
                    git branch: "${GITOPS_BRANCH}",
                        credentialsId: 'github-all-repo-pat',
                        url: "${GITOPS_REPOSITORY}",
                        poll: false,
                        changelog: false

                    withCredentials([
                        gitUsernamePassword(
                            credentialsId: 'github-all-repo-pat',
                            gitToolName: 'Default'
                        )
                    ]) {
                        sh '''
                            docker run --rm \\
                              --user "$(id -u):$(id -g)" \\
                              --volumes-from "${JENKINS_CONTAINER_ID:-$HOSTNAME}" \\
                              --workdir "$PWD" \\
                              --env IMAGE_NAME \\
                              --env IMAGE_TAG \\
                              "$YQ_IMAGE" \\
                              -i \\
                              '(.images[] | select(.name == strenv(IMAGE_NAME))).newTag = strenv(IMAGE_TAG) | (.images[] | select(.name == strenv(IMAGE_NAME)) | .newTag) style="double"' \\
                              "$GITOPS_MANIFEST"

                            git diff --check
                            git config user.name 'Jenkins'
                            git config user.email 'jenkins@narrativ.ci'
                            git add "$GITOPS_MANIFEST"

                            if git diff --cached --quiet; then
                                echo "GitOps already points to $IMAGE_TAG; nothing to commit."
                                exit 0
                            fi

                            git commit -m "deploy(narrativ-dev): $IMAGE_TAG"
                            git push origin "HEAD:$GITOPS_BRANCH"
                        '''
                    }
                }
            }
        }
    }

    post {
        always {
            // The test results are published whether the build passed or not, so a failed test shows up on the build
            // page (and the number of tests is graphed over the builds). This only reads files the Test stage wrote and
            // is wrapped: a missing plugin or report must never change the result of the build, nor skip the cleanup below.
            script {
                try {
                    junit allowEmptyResults: true, testResults: 'target/surefire-reports/*.xml'
                } catch (err) {
                    echo "Test results not published: ${err.message}"
                }
            }
            // Keep only this build's image on the agent. The agent builds with the legacy builder, where an image's
            // layers are the cache that keeps the next build fast, so the latest one stays and every older tag of the
            // same image goes. Skipped when this build made no image, so a failed build never deletes the cache.
            sh '''
                if docker image inspect "$IMAGE_NAME:${IMAGE_TAG:-none}" > /dev/null 2>&1; then
                    docker images "$IMAGE_NAME" --format '{{.Tag}}' \\
                      | grep -vx "$IMAGE_TAG" \\
                      | xargs -r -I{} docker image rm "$IMAGE_NAME:{}" || true
                fi
                docker builder prune --force --filter until=72h || true
            '''
        }
        unsuccessful {
            // The JaCoCo report of a failed build, so the reason can be read from the build page: which lines the tests
            // do not reach when the coverage gate fails (target/site/jacoco/index.html). Only failed builds keep it, the
            // report is a few MB. The Test stage writes the report before the gate runs, so it exists in that case too.
            // Wrapped like the test results above.
            script {
                try {
                    archiveArtifacts artifacts: 'target/site/jacoco/**', allowEmptyArchive: true
                } catch (err) {
                    echo "JaCoCo report not archived: ${err.message}"
                }
            }
        }
    }
}
