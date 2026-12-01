pipeline {
    agent any

    tools {
        jdk 'jdk21'
        maven 'maven3'
    }

    environment {
        DOCKER_IMAGE = 'numeric'
        REPORT_DIR = 'security-reports'
    }

    options {
        timestamps()
        disableConcurrentBuilds()
    }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
                sh '''
                    mkdir -p "$REPORT_DIR"
                    git --version
                '''
            }
        }

        stage('Verify Tools') {
            steps {
                sh '''
                    java -version
                    mvn -version
                    docker --version
                    gitleaks version
                    kubectl version --client
                '''
            }
        }

        // stage('Gitleaks Secret Scanning') {
        //     steps {
        //         sh '''
        //             set -e
        //             gitleaks dir . \
        //                 --redact \
        //                 --exit-code 1 \
        //                 --report-format json \
        //                 --report-path "$REPORT_DIR/gitleaks.json"
        //         '''
        //     }

        //     post {
        //         always {
        //             archiveArtifacts artifacts: 'security-reports/*', allowEmptyArchive: true
        //         }
        //     }
        // }

        stage('Build & Test') {
            steps {
                sh 'mvn clean verify'
            }
        }

        stage('SonarQube Analysis') {
            steps {
                withSonarQubeEnv('sonarqube') {
                    sh '''
                        mvn sonar:sonar \
                          -Dsonar.projectKey=numeric \
                          -Dsonar.coverage.jacoco.xmlReportPaths=target/site/jacoco/jacoco.xml
                    '''
                }
            }
        }

        stage('Quality Gate') {
            steps {
                timeout(time: 5, unit: 'MINUTES') {
                    waitForQualityGate abortPipeline: true
                }
            }
        }

        stage('Archive Artifact') {
            steps {
                archiveArtifacts artifacts: 'target/*.jar', fingerprint: true
            }
        }

        stage('Mutation Tests - PIT') {
            steps {
                catchError(buildResult: 'SUCCESS', stageResult: 'UNSTABLE') {
                    sh 'mvn org.pitest:pitest-maven:mutationCoverage'
                }
            }

            post {
                always {
                    archiveArtifacts(
                        allowEmptyArchive: true,
                        artifacts: 'target/pit-reports/**'
                    )

                    echo 'PIT reports archived successfully.'
                }
            }
        }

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
                        IMAGE=${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}
                        LATEST=${DOCKER_USER}/${DOCKER_IMAGE}:latest

                        docker build -t $IMAGE -t $LATEST .
                    '''
                }
            }
        }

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
                        echo "$DOCKER_PASS" | docker login -u "$DOCKER_USER" --password-stdin

                        docker push ${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}
                        docker push ${DOCKER_USER}/${DOCKER_IMAGE}:latest

                        docker logout
                    '''
                }
            }
        }

        stage('Deploy to Kubernetes') {
            steps {
                withCredentials([
                    file(
                        credentialsId: 'kubeconfig-devsecops',
                        variable: 'KUBECONFIG_FILE'
                    ),
                    usernamePassword(
                        credentialsId: 'dockerhub-creds',
                        usernameVariable: 'DOCKER_USER',
                        passwordVariable: 'DOCKER_PASS'
                    )
                ]) {
                    sh '''
                        export KUBECONFIG=$KUBECONFIG_FILE

                        IMAGE=${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}

                        kubectl apply -f k8s_deployment_service.yaml

                        kubectl set image deployment/numeric-app \
                            devsecops-container=$IMAGE

                        kubectl rollout status deployment/numeric-app --timeout=300s

                        kubectl get pods
                        kubectl get svc
                    '''
                }
            }
        }
    }

    post {
        always {
            junit allowEmptyResults: true,
                testResults: 'target/surefire-reports/*.xml'

            archiveArtifacts allowEmptyArchive: true,
                artifacts: 'target/site/jacoco/**'
        }

        success {
            echo 'Build and Deployment Successful!'
        }

        failure {
            echo 'Build or Deployment Failed!'
        }
    }
}