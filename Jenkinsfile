
pipeline {
    agent any

    tools {
        jdk 'jdk21'
        maven 'maven3'
    }

    environment {
        DOCKER_IMAGE = 'numeric'
    }

    options {
        timestamps()
        disableConcurrentBuilds()
    }

    stages {

        stage('Git Checkout') {
            steps {
                checkout scm
            }
        }

        stage('Java and Maven Versions') {
            steps {
                sh '''
                    java -version
                    javac -version
                    mvn -version
                    docker --version
                    kubectl version --client
                '''
            }
        }

        stage('Build and Test') {
            steps {
                sh 'mvn clean verify'
            }
        }

        stage('Archive Build Artifact') {
            steps {
                archiveArtifacts(
                    artifacts: 'target/*.jar',
                    fingerprint: true
                )
            }
        }

        stage('Docker Build') {
            steps {
                withCredentials([
                    usernamePassword(
                        credentialsId: 'dockerhub-creds',
                        usernameVariable: 'DOCKERHUB_USERNAME',
                        passwordVariable: 'DOCKERHUB_PASSWORD'
                    )
                ]) {
                    sh '''
                        set -eu

                        IMAGE="${DOCKERHUB_USERNAME}/${DOCKER_IMAGE}:${BUILD_NUMBER}"
                        LATEST="${DOCKERHUB_USERNAME}/${DOCKER_IMAGE}:latest"

                        echo "Building Docker image: ${IMAGE}"

                        docker build -t "${IMAGE}" -t "${LATEST}" .
                    '''
                }
            }
        }

        stage('Docker Push to Docker Hub') {
            steps {
                withCredentials([
                    usernamePassword(
                        credentialsId: 'dockerhub-creds',
                        usernameVariable: 'DOCKERHUB_USERNAME',
                        passwordVariable: 'DOCKERHUB_PASSWORD'
                    )
                ]) {
                    sh '''
                        set -eu

                        echo "$DOCKERHUB_PASSWORD" | docker login \
                            --username "$DOCKERHUB_USERNAME" \
                            --password-stdin

                        trap 'docker logout >/dev/null 2>&1 || true' EXIT

                        docker push "${DOCKERHUB_USERNAME}/${DOCKER_IMAGE}:${BUILD_NUMBER}"

                        docker push "${DOCKERHUB_USERNAME}/${DOCKER_IMAGE}:latest"
                    '''
                }
            }
        }

        stage('Debug Kubernetes Configuration') {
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

                        echo "Current Kubernetes Context:"
                        kubectl config current-context

                        echo "Kubernetes Cluster:"
                        kubectl cluster-info

                        echo "Kubernetes Nodes:"
                        kubectl get nodes
                    '''
                }
            }
        }

        stage('Kubernetes Deploy') {
            steps {
                withCredentials([
                    file(
                        credentialsId: 'kubeconfig-devsecops',
                        variable: 'KUBECONFIG_FILE'
                    ),
                    usernamePassword(
                        credentialsId: 'dockerhub-creds',
                        usernameVariable: 'DOCKERHUB_USERNAME',
                        passwordVariable: 'DOCKERHUB_PASSWORD'
                    )
                ]) {
                    sh '''
                        set -eu

                        export KUBECONFIG="$KUBECONFIG_FILE"

                        IMAGE="${DOCKERHUB_USERNAME}/${DOCKER_IMAGE}:${BUILD_NUMBER}"

                        echo "=================================="
                        echo "Kubernetes Deployment Started"
                        echo "Image: ${IMAGE}"
                        echo "=================================="

                        # Verify Kubernetes connectivity
                        kubectl get nodes

                        # Apply Kubernetes manifests
                        kubectl apply -f k8s_deployment_service.yaml

                        # Update application image
                        kubectl set image deployment/numeric-app \
                            devsecops-container="${IMAGE}"

                        # Wait for rollout
                        if ! kubectl rollout status deployment/numeric-app --timeout=180s; then

                            echo "Deployment failed. Collecting diagnostics..."

                            kubectl get deployment numeric-app
                            kubectl get pods -o wide
                            kubectl describe deployment numeric-app
                            kubectl get events --sort-by='.lastTimestamp' | tail -30

                            exit 1
                        fi

                        echo "=================================="
                        echo "Deployment Successful"
                        echo "=================================="

                        kubectl get deployment numeric-app
                        kubectl get pods -o wide
                        kubectl get services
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
                artifacts: 'target/site/jacoco/**'
            )
        }

        success {
            echo 'BUILD SUCCESSFUL: Java 21, Maven, Tests, Docker Build, Docker Push and Kubernetes Deployment completed!'
        }

        failure {
            echo 'BUILD FAILED! Check Jenkins Console Output.'
        }

        cleanup {
            echo 'Pipeline execution completed.'
        }
    }
}
