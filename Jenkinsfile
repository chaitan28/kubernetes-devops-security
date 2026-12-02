
pipeline {
    agent any

    tools {
        jdk 'jdk21'
        maven 'maven3'
    }

    parameters {
        booleanParam(
            name: 'RUN_DAST',
            defaultValue: false,
            description: 'Run OWASP ZAP against staging'
        )

        string(
            name: 'ZAP_TARGET_URL',
            defaultValue: '',
            description: 'Approved staging application URL'
        )
    }

    environment {
        DOCKER_IMAGE = 'numeric'
        REPORT_DIR = 'security-reports'

        SONAR_PROJECT_KEY = 'numeric'
        TRIVY_SEVERITY = 'CRITICAL,HIGH'
        DEPENDENCY_CVSS = '7'
    }

    options {
        timestamps()
        disableConcurrentBuilds()
        skipDefaultCheckout(true)

        buildDiscarder(
            logRotator(
                numToKeepStr: '20',
                artifactNumToKeepStr: '10'
            )
        )
    }

    stages {

        // 1. CHECKOUT
        stage('Checkout') {
            steps {
                checkout scm

                sh '''
                    set -eu

                    mkdir -p "$REPORT_DIR"

                    echo "Source checkout successful"

                    git --version
                    git rev-parse HEAD
                '''
            }
        }

        // 2. VERIFY TOOLS
        stage('Verify Tools') {
            steps {
                sh '''
                    set -eu

                    echo "===== JAVA ====="
                    java -version

                    echo "===== MAVEN ====="
                    mvn -version

                    echo "===== DOCKER ====="
                    docker --version

                    echo "===== KUBECTL ====="
                    kubectl version --client

                    echo "===== GITLEAKS ====="
                    gitleaks version

                    echo "===== TRIVY ====="
                    trivy --config "" --version

                    echo "===== SYFT ====="
                    syft version

                    echo "===== COSIGN ====="
                    cosign version

                    echo "===== CHECKOV ====="
                    checkov --version

                    echo "===== HADOLINT ====="
                    hadolint --version

                    echo "===== DEPENDENCY CHECK ====="
                    dependency-check.sh --version
                '''
            }
        }

        // // 3. SECRET SCANNING
        // stage('Gitleaks Secret Scanning') {
        //     steps {
        //         sh '''
        //             set -eu

        //             gitleaks detect \
        //                 --source . \
        //                 --redact \
        //                 --exit-code 1 \
        //                 --report-format json \
        //                 --report-path "$REPORT_DIR/gitleaks.json"
        //         '''
        //     }
        // }

        // // 4. FILESYSTEM SECURITY
        // stage('Trivy Filesystem Scanning') {
        //     steps {
        //         sh '''
        //             set -eu

        //             mkdir -p "$REPORT_DIR"

        //             echo "Checking Trivy HTML template..."
        //             test -s /opt/trivy/templates/html.tpl

        //             echo "Generating Trivy HTML report..."

        //             trivy --config "" fs \
        //                 --scanners vuln,misconfig,secret \
        //                 --severity "$TRIVY_SEVERITY" \
        //                 --ignore-unfixed \
        //                 --format template \
        //                 --template "@/opt/trivy/templates/html.tpl" \
        //                 --output "$REPORT_DIR/trivy-fs.html" \
        //                 .

        //             echo "Generating Trivy JSON report..."

        //             trivy --config "" fs \
        //                 --scanners vuln,misconfig,secret \
        //                 --severity "$TRIVY_SEVERITY" \
        //                 --ignore-unfixed \
        //                 --format json \
        //                 --output "$REPORT_DIR/trivy-fs.json" \
        //                 .

        //             ls -lh "$REPORT_DIR/trivy-fs.html" "$REPORT_DIR/trivy-fs.json"

        //             test -s "$REPORT_DIR/trivy-fs.html"
        //             test -s "$REPORT_DIR/trivy-fs.json"

        //             trivy --config "" fs \
        //                 --scanners vuln,misconfig,secret \
        //                 --severity "$TRIVY_SEVERITY" \
        //                 --ignore-unfixed \
        //                 --exit-code 1 \
        //                 .
        //         '''
        //     }

        //     post {
        //         always {
        //             archiveArtifacts(
        //                 artifacts: 'security-reports/trivy-fs.*',
        //                 allowEmptyArchive: true,
        //                 fingerprint: true
        //             )

        //             publishHTML(target: [
        //                 allowMissing: true,
        //                 alwaysLinkToLastBuild: true,
        //                 keepAll: true,
        //                 reportDir: 'security-reports',
        //                 reportFiles: 'trivy-fs.html',
        //                 reportName: 'Trivy Filesystem Security Report'
        //             ])
        //         }
        //     }
        // }

        // 5. DOCKERFILE SECURITY
        stage('Hadolint Dockerfile Scan') {
            steps {
                sh '''
                    set -eu

                    mkdir -p "$REPORT_DIR"
                    test -f Dockerfile

                    set +e
                    hadolint --format json Dockerfile \
                        > "$REPORT_DIR/hadolint.json"
                    HADOLINT_STATUS=$?
                    set -e

                    if [ ! -s "$REPORT_DIR/hadolint.json" ]; then
                        echo "[]" > "$REPORT_DIR/hadolint.json"
                    fi

                    echo "Hadolint exit code: $HADOLINT_STATUS"
                    cat "$REPORT_DIR/hadolint.json"

                    if [ "$HADOLINT_STATUS" -ne 0 ]; then
                        exit "$HADOLINT_STATUS"
                    fi
                '''
            }

            post {
                always {
                    archiveArtifacts(
                        artifacts: 'security-reports/hadolint.json',
                        allowEmptyArchive: true,
                        fingerprint: true
                    )
                    echo 'Hadolint report archived.'
                }
            }
        }


        // 6. MAVEN BUILD
        stage('Build & Test') {
            steps {
                sh '''
                    set -eu

                    mvn clean verify
                '''
            }
        }

        // 7. JACOCO
        stage('JaCoCo Code Coverage') {
            steps {
                sh '''
                    set -eu

                    test -f target/site/jacoco/jacoco.xml
                '''

                archiveArtifacts(
                    artifacts: 'target/site/jacoco/**',
                    fingerprint: true
                )
            }
        }

        // 8. SONARQUBE SAST
        stage('SonarQube Analysis') {
            steps {
                withSonarQubeEnv('sonarqube') {
                    sh '''
                        set -eu

                        mvn sonar:sonar \
                            -Dsonar.projectKey="$SONAR_PROJECT_KEY" \
                            -Dsonar.coverage.jacoco.xmlReportPaths=target/site/jacoco/jacoco.xml
                    '''
                }
            }
        }

        // 9. QUALITY GATE
        stage('SonarQube Quality Gate') {
            steps {
                timeout(time: 5, unit: 'MINUTES') {
                    waitForQualityGate abortPipeline: true
                }
            }
        }

//         // 10. DEPENDENCY SCANNING  -------------- CAN BE DONE BY TRIVY FILESYSTEM SCAN, SO COMMENTING OUT FOR NOW-----
//  stage('OWASP Dependency Check') {
//     steps {
//         sh '''
//             set -eu

//             mkdir -p "$REPORT_DIR/dependency-check"

//             dependency-check.sh \
//                 --project "Numeric Spring Boot" \
//                 --scan . \
//                 --data /var/lib/jenkins/.dependency-check-data \
//                 --format HTML \
//                 --format JSON \
//                 --out "$REPORT_DIR/dependency-check" \
//                 --failOnCVSS "$DEPENDENCY_CVSS"
//         '''
//     }

//     post {
//         always {
//             archiveArtifacts(
//                 artifacts: 'security-reports/dependency-check/**',
//                 allowEmptyArchive: true,
//                 fingerprint: true
//             )

//             echo 'OWASP Dependency Check reports archived.'
//         }
//     }
// }

        // 11. KUBERNETES SECURITY
        stage('Checkov Kubernetes Scan') {
            steps {
                sh '''
                    set -eu
                    mkdir -p "$REPORT_DIR"

                    set +e
                    checkov \
                        --file k8s_deployment_service.yaml \
                        --framework kubernetes \
                        --output cli \
                        > "$REPORT_DIR/checkov.txt" 2>&1
                    CHECKOV_CLI_STATUS=$?

                    checkov \
                        --file k8s_deployment_service.yaml \
                        --framework kubernetes \
                        --output json \
                        > "$REPORT_DIR/checkov.json"
                    CHECKOV_JSON_STATUS=$?
                    set -e

                    echo "Checkov CLI exit code: $CHECKOV_CLI_STATUS"
                    echo "Checkov JSON exit code: $CHECKOV_JSON_STATUS"

                    if [ "$CHECKOV_CLI_STATUS" -ne 0 ]; then
                        exit "$CHECKOV_CLI_STATUS"
                    fi

                    if [ "$CHECKOV_JSON_STATUS" -ne 0 ]; then
                        exit "$CHECKOV_JSON_STATUS"
                    fi
                '''
            }

            post {
                always {
                    archiveArtifacts(
                        artifacts: 'security-reports/checkov.*',
                        allowEmptyArchive: true,
                        fingerprint: true
                    )
                    echo 'Checkov report archived.'
                }
            }
        }

        // 12. ARCHIVE APPLICATION
        stage('Archive Artifact') {
            steps {
                archiveArtifacts(
                    artifacts: 'target/*.jar',
                    fingerprint: true
                )
            }
        }

        // 13. PIT MUTATION TESTING
        stage('Mutation Tests - PIT') {
            steps {
                catchError(
                    buildResult: 'SUCCESS',
                    stageResult: 'UNSTABLE'
                ) {
                    sh '''
                        mvn org.pitest:pitest-maven:mutationCoverage
                    '''
                }
            }

            post {
                always {
                    archiveArtifacts(
                        allowEmptyArchive: true,
                        artifacts: 'target/pit-reports/**'
                    )
                }
            }
        }

        // 14. DOCKER BUILD
        stage('Build Docker Image') {
            steps {
                withCredentials([
                    usernamePassword(
                        credentialsId: 'dockerhub-creds',
                        usernameVariable: 'DOCKER_USER',
                        passwordVariable: 'DOCKER_PASS'
                    )
                ]) {
                    sh '''
                        set -eu

                        IMAGE="${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}"
                        LATEST="${DOCKER_USER}/${DOCKER_IMAGE}:latest"

                        docker build \
                            --pull \
                            -t "$IMAGE" \
                            -t "$LATEST" .
                    '''
                }
            }
        }

        // 15. TRIVY IMAGE SCAN
        stage('Trivy Container Security') {
            steps {
                withCredentials([
                    usernamePassword(
                        credentialsId: 'dockerhub-creds',
                        usernameVariable: 'DOCKER_USER',
                        passwordVariable: 'DOCKER_PASS'
                    )
                ]) {
                    sh '''
                        set -eu

                        IMAGE="${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}"

                        # Generate HTML report
                        trivy --config "" image \
                            --severity "$TRIVY_SEVERITY" \
                            --ignore-unfixed \
                            --format template \
                            --template "@contrib/html.tpl" \
                            --output "$REPORT_DIR/trivy-image.html" \
                            "$IMAGE"

                        # Generate JSON report
                        trivy --config "" image \
                            --severity "$TRIVY_SEVERITY" \
                            --ignore-unfixed \
                            --format json \
                            --output "$REPORT_DIR/trivy-image.json" \
                            "$IMAGE"

                        # Enforce the configured security policy
                        trivy --config "" image \
                            --severity "$TRIVY_SEVERITY" \
                            --ignore-unfixed \
                            --exit-code 1 \
                            "$IMAGE"
                    '''
                }
            }

            post {
                always {
                    publishHTML(target: [
                        allowMissing: true,
                        alwaysLinkToLastBuild: true,
                        keepAll: true,
                        reportDir: 'security-reports',
                        reportFiles: 'trivy-image.html',
                        reportName: 'Trivy Image Security Report'
                    ])
                    archiveArtifacts(
                        allowEmptyArchive: true,
                        artifacts: 'security-reports/trivy-image.*',
                        fingerprint: true
                    )
                }
            }
        }

        // 16. SBOM
        stage('Syft SBOM') {
            steps {
                withCredentials([
                    usernamePassword(
                        credentialsId: 'dockerhub-creds',
                        usernameVariable: 'DOCKER_USER',
                        passwordVariable: 'DOCKER_PASS'
                    )
                ]) {
                    sh '''
                        set -eu

                        IMAGE="${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}"

                        syft "$IMAGE" \
                            -o cyclonedx-json="$REPORT_DIR/sbom.cdx.json"

                        syft "$IMAGE" \
                            -o spdx-json="$REPORT_DIR/sbom.spdx.json"
                    '''
                }
            }

            post {
                always {
                    echo 'Syft SBOM post actions'
                    archiveArtifacts(
                        allowEmptyArchive: true,
                        artifacts: 'security-reports/sbom.*.json'
                    )
                }
            }
        }

        // 17. PUSH IMAGE
        stage('Push Docker Image') {
            steps {
                withCredentials([
                    usernamePassword(
                        credentialsId: 'dockerhub-creds',
                        usernameVariable: 'DOCKER_USER',
                        passwordVariable: 'DOCKER_PASS'
                    )
                ]) {
                    sh '''
                        set +x
                        set -eu

                        echo "$DOCKER_PASS" | docker login \
                            -u "$DOCKER_USER" \
                            --password-stdin

                        trap 'docker logout >/dev/null 2>&1 || true' EXIT

                        docker push \
                            "${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}"

                        docker push \
                            "${DOCKER_USER}/${DOCKER_IMAGE}:latest"

                        DIGEST_REF=$(docker image inspect \
                            --format '{{index .RepoDigests 0}}' \
                            "${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}")

                        case "$DIGEST_REF" in
                            *@sha256:*) ;;
                            *)
                                echo "Image digest not found"
                                exit 1
                                ;;
                        esac

                        printf '%s' "$DIGEST_REF" > .image-digest
                    '''
                }
            }
        }

        // 18. COSIGN SIGNING
        stage('Cosign Image Signing') {
            steps {
                withCredentials([
                    file(
                        credentialsId: 'cosign-private-key',
                        variable: 'COSIGN_KEY'
                    ),
                    string(
                        credentialsId: 'cosign-key-password',
                        variable: 'COSIGN_PASSWORD'
                    ),
                    usernamePassword(
                        credentialsId: 'dockerhub-creds',
                        usernameVariable: 'DOCKER_USER',
                        passwordVariable: 'DOCKER_PASS'
                    )
                ]) {
                    sh '''
                        set +x
                        set -eu

                        IMAGE_DIGEST=$(cat .image-digest)

                        echo "$DOCKER_PASS" | docker login \
                            -u "$DOCKER_USER" \
                            --password-stdin

                        trap 'docker logout >/dev/null 2>&1 || true' EXIT

                        export COSIGN_PASSWORD

                        cosign sign \
                            --key "$COSIGN_KEY" \
                            --yes "$IMAGE_DIGEST"
                    '''
                }
            }
        }

        // 19. COSIGN VERIFICATION
        stage('Cosign Signature Verification') {
            steps {
                withCredentials([
                    file(
                        credentialsId: 'cosign-public-key',
                        variable: 'COSIGN_PUBLIC_KEY'
                    )
                ]) {
                    sh '''
                        set -eu

                        IMAGE_DIGEST=$(cat .image-digest)

                        cosign verify \
                            --key "$COSIGN_PUBLIC_KEY" \
                            "$IMAGE_DIGEST"
                    '''
                }
            }
        }

        // 20. KUBERNETES MANIFEST VALIDATION
        stage('Kubernetes Manifest Validation') {
            steps {
                withCredentials([
                    file(
                        credentialsId: 'kubeconfig-devsecops',
                        variable: 'KUBECONFIG_FILE'
                    )
                ]) {
                    sh '''
                        set -eu

                        export KUBECONFIG="$KUBECONFIG_FILE"

                        kubectl apply \
                            --dry-run=server \
                            -f k8s_deployment_service.yaml
                    '''
                }
            }
        }

        // 21. KUBERNETES DEPLOYMENT
        stage('Deploy to Kubernetes') {
            steps {
                withCredentials([
                    file(
                        credentialsId: 'kubeconfig-devsecops',
                        variable: 'KUBECONFIG_FILE'
                    )
                ]) {
                    sh '''
                        set -eu

                        export KUBECONFIG="$KUBECONFIG_FILE"

                        IMAGE_DIGEST=$(cat .image-digest)

                        kubectl apply \
                            -f k8s_deployment_service.yaml

                        kubectl set image deployment/numeric-app \
                            devsecops-container="$IMAGE_DIGEST"

                        kubectl rollout status deployment/numeric-app \
                            --timeout=300s

                        kubectl get pods
                        kubectl get svc
                    '''
                }
            }
        }

        // 22. DAST
        stage('OWASP ZAP DAST') {
            when {
                expression {
                    return params.RUN_DAST &&
                        params.ZAP_TARGET_URL?.trim()
                }
            }

            steps {
                sh '''
                    set -eu

                    docker run --rm \
                        --network host \
                        -v "$WORKSPACE/$REPORT_DIR:/zap/wrk/:rw" \
                        ghcr.io/zaproxy/zaproxy:stable \
                        zap-baseline.py \
                        -t "$ZAP_TARGET_URL" \
                        -r zap-report.html \
                        -J zap-report.json \
                        -I

                    test -f "$REPORT_DIR/zap-report.html"
                '''
            }

            post {
                always {
                    echo 'OWASP ZAP DAST post actions'
                    archiveArtifacts(
                        allowEmptyArchive: true,
                        artifacts: 'security-reports/zap-report.*'
                    )
                }
            }
        }

        // 23. FALCO STATUS
        stage('Falco Runtime Security') {
            steps {
                withCredentials([
                    file(
                        credentialsId: 'kubeconfig-devsecops',
                        variable: 'KUBECONFIG_FILE'
                    )
                ]) {
                    sh '''
                        set -eu

                        export KUBECONFIG="$KUBECONFIG_FILE"

                        if kubectl get namespace falco >/dev/null 2>&1; then
                            kubectl get daemonset -n falco
                            kubectl get pods -n falco
                        else
                            echo "WARNING: Falco is not installed."
                        fi
                    '''
                }
            }
        }
    }

    post {

        always {
            junit(
                allowEmptyResults: true,
                testResults: 'target/surefire-reports/*.xml'
            )

            archiveArtifacts(
                allowEmptyArchive: true,
                artifacts: 'security-reports/**,target/site/jacoco/**,target/pit-reports/**,.image-digest',
                fingerprint: true
            )
        }

        success {
            echo '''
            ========================================
               DEVSECOPS PIPELINE SUCCESSFUL
            ========================================
               Gitleaks
               Trivy Filesystem
               Hadolint
               Maven Build & Test
               JaCoCo Coverage
               SonarQube SAST
               SonarQube Quality Gate
               OWASP Dependency Check
               Checkov
               PIT Mutation Testing
               Docker Build
               Trivy Image Scan
               Syft SBOM
               Docker Hub Push
               Cosign Signing
               Cosign Verification
               Kubernetes Deployment
               OWASP ZAP (Optional)
               Falco Status Check
            ========================================
            '''
        }

        failure {
            echo 'DEVSECOPS PIPELINE FAILED. Check the failed stage and reports.'
        }

        cleanup {
            echo 'Pipeline execution completed.'
        }
    }
}
