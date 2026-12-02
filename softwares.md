# **Complete open-source DevSecOps implementation**

We will retain your existing Azure VM and Jenkins infrastructure. The implementation will use **open-source security tools only**, without introducing paid security platforms or additional cloud infrastructure.

The objective is to turn your existing Numeric Spring Boot application pipeline into an end-to-end DevSecOps pipeline.



Open-source toolchain

Existing infrastructure retained



## **1. Final architecture**

## **Azure VM – DevSecOps platform**

**Jenkins 2.580.2**

JDK 21 · Maven 3.8.7 · Existing Jenkins tools

**Source security**

Gitleaks · Trivy · Hadolint

**Application security**

SonarQube · JaCoCo · OWASP Dependency-Check

**Container security**

Trivy · Syft · Cosign

**Infrastructure security**

Checkov · Kubectl

**Docker Hub**

numeric:BUILD_NUMBER · numeric:latest · Signed image

**Existing Kubernetes deployment**

numeric-app · devsecops-container · rollout validation

**Post-deployment security**

OWASP ZAP · Falco · Prometheus · Grafana

## **2. Open-source tools**

| Security area       | Tool                      | Purpose                                        |
| ------------------- | ------------------------- | ---------------------------------------------- |
| Secret detection    | Gitleaks                  | Detect exposed credentials                     |
| Filesystem scanning | Trivy                     | Vulnerabilities, secrets and misconfigurations |
| Dockerfile linting  | Hadolint                  | Dockerfile best practices                      |
| SAST                | SonarQube Community Build | Static code analysis                           |
| Coverage            | JaCoCo                    | Code coverage                                  |
| *SCA                | *OWASP Dependency-Check   | *Dependency vulnerabilities                     |
| IaC security        | Checkov                   | Kubernetes and Terraform scanning              |
| Image scanning      | Trivy                     | Container vulnerabilities                      |
| SBOM                | Syft                      | Software Bill of Materials                     |
| Image signing       | Cosign                    | Image authenticity                             |
| DAST                | OWASP ZAP                 | Dynamic application testing                    |
| Runtime security    | Falco                     | Runtime threat detection                       |
| Monitoring          | Prometheus                | Metrics                                        |
| Dashboards          | Grafana                   | Visualization                                  |

All are open-source projects. Some have optional commercial services, but we will not depend on those services.

## **3. Jenkins credentials configuration**

Retain your existing credentials and add the following three:

| Credential ID          | Type              | Required    |
| ---------------------- | ----------------- | ----------- |
| `dockerhub-creds`      | Username/password | Existing    |
| `kubeconfig-devsecops` | Secret file       | Existing    |
| `sonarqube-token`      | Secret text       | Yes         |
| `cosign-private-key`   | Secret file       | Yes         |
| `cosign-public-key`    | Secret file       | Yes         |
| `cosign-key-password`  | Secret text       | Yes         |
| `nvd-api-key`          | Secret text       | Recommended |

The NVD API key is free to obtain and improves OWASP Dependency-Check database updates. It is not a paid scanner subscription.

## **4. Complete Jenkinsfile**

The following pipeline retains your existing deployment names and image tags. It also adds filesystem scanning, security reports, digest-based signing and verification, and an optional DAST gate.

**Important assumptions:**

- Your repository contains `Dockerfile`, `pom.xml` and `k8s_deployment_service.yaml`.
- JaCoCo is configured in your existing Maven POM.
- SonarQube is registered in Jenkins as `sonarqube`.
- Falco is installed separately in Kubernetes.
- ZAP runs only when you explicitly enable it and supply an approved staging URL.

```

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
            description: 'Run OWASP ZAP against an approved staging URL'
        )
        string(
            name: 'ZAP_TARGET_URL',
            defaultValue: '',
            description: 'Approved staging application URL'
        )
    }

    environment {
        DOCKER_IMAGE = 'numeric'
        SONAR_PROJECT_KEY = 'numeric'

        TRIVY_SEVERITY = 'CRITICAL,HIGH'
        DEPENDENCY_CVSS = '7'

        REPORT_DIR = 'security-reports'
        IMAGE_DIGEST_FILE = '.image-digest'
    }

    options {
        timestamps()
        disableConcurrentBuilds()
        skipDefaultCheckout(true)
        buildDiscarder(logRotator(
            numToKeepStr: '20',
            artifactNumToKeepStr: '10'
        ))
    }

    stages {

        stage('Checkout') {
            steps {
                checkout scm

                sh '''
                    set -eu

                    mkdir -p "$REPORT_DIR"

                    echo "Source checkout successful"
                    git rev-parse HEAD
                '''
            }
        }

        stage('Verify Tools') {
            steps {
                sh '''
                    set -eu

                    java -version
                    mvn -version
                    docker --version
                    kubectl version --client

                    gitleaks version
                    trivy --version
                    syft version
                    cosign version
                    checkov --version
                    hadolint --version
                    dependency-check.sh --version
                '''
            }
        }

        stage('Gitleaks Secret Scanning') {
            steps {
                sh '''
                    set -eu

                    gitleaks detect \
                        --source . \
                        --redact \
                        --exit-code 1 \
                        --report-format json \
                        --report-path "$REPORT_DIR/gitleaks.json"
                '''
            }
        }

        stage('Trivy Filesystem Scanning') {
            steps {
                sh '''
                    set -eu

                    trivy fs \
                        --scanners vuln,misconfig,secret \
                        --severity "$TRIVY_SEVERITY" \
                        --ignore-unfixed \
                        --format json \
                        --output "$REPORT_DIR/trivy-fs.json" \
                        .

                    trivy fs \
                        --scanners vuln,misconfig,secret \
                        --severity "$TRIVY_SEVERITY" \
                        --ignore-unfixed \
                        --exit-code 1 \
                        .
                '''
            }
        }

        stage('Dockerfile Security Lint') {
            steps {
                sh '''
                    set -eu
                    test -f Dockerfile
                    hadolint Dockerfile
                '''
            }
        }

        stage('Maven Build and Unit Testing') {
            steps {
                sh '''
                    set -eu
                    mvn clean verify
                '''
            }
        }

        stage('JaCoCo Code Coverage') {
            steps {
                sh '''
                    set -eu

                    mvn jacoco:report

                    test -f target/site/jacoco/jacoco.xml
                    test -f target/site/jacoco/index.html
                '''

                archiveArtifacts(
                    artifacts: 'target/site/jacoco/**',
                    fingerprint: true
                )
            }
        }

        stage('SonarQube SAST') {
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

        stage('SonarQube Quality Gate') {
            steps {
                timeout(time: 10, unit: 'MINUTES') {
                    waitForQualityGate abortPipeline: true
                }
            }
        }

        stage('OWASP Dependency Check') {
            steps {
                withCredentials([
                    string(
                        credentialsId: 'nvd-api-key',
                        variable: 'NVD_API_KEY'
                    )
                ]) {
                    sh '''
                        set -eu

                        mkdir -p "$REPORT_DIR/dependency-check"

                        dependency-check.sh \
                            --project "Numeric Spring Boot" \
                            --scan . \
                            --nvdApiKey "$NVD_API_KEY" \
                            --format HTML \
                            --format JSON \
                            --out "$REPORT_DIR/dependency-check" \
                            --failOnCVSS "$DEPENDENCY_CVSS"
                    '''
                }
            }
        }

        stage('Checkov Kubernetes Security') {
            steps {
                sh '''
                    set -eu

                    checkov \
                        --file k8s_deployment_service.yaml \
                        --framework kubernetes \
                        --output json \
                        > "$REPORT_DIR/checkov.json"
                '''
            }
        }

        stage('Archive Application Artifact') {
            steps {
                archiveArtifacts(
                    artifacts: 'target/*.jar',
                    fingerprint: true
                )
            }
        }

        stage('Docker Image Build') {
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

                        trivy image \
                            --severity "$TRIVY_SEVERITY" \
                            --ignore-unfixed \
                            --format json \
                            --output "$REPORT_DIR/trivy-image.json" \
                            "$IMAGE"

                        trivy image \
                            --severity "$TRIVY_SEVERITY" \
                            --ignore-unfixed \
                            --exit-code 1 \
                            "$IMAGE"
                    '''
                }
            }
        }

        stage('Generate SBOM') {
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
                        set +x
                        set -eu

                        echo "$DOCKER_PASS" | docker login \
                            --username "$DOCKER_USER" \
                            --password-stdin

                        docker push "${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}"
                        docker push "${DOCKER_USER}/${DOCKER_IMAGE}:latest"

                        docker logout

                        IMAGE="${DOCKER_USER}/${DOCKER_IMAGE}:${BUILD_NUMBER}"

                        DIGEST_REF=$(docker image inspect \
                            --format '{{index .RepoDigests 0}}' "$IMAGE")

                        case "$DIGEST_REF" in
                            *@sha256:*) ;;
                            *)
                                echo "Unable to resolve immutable image digest"
                                exit 1
                                ;;
                        esac

                        printf '%s' "$DIGEST_REF" > "$IMAGE_DIGEST_FILE"

                        echo "Image digest resolved successfully"
                    '''
                }
            }
        }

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
                    )
                ]) {
                    sh '''
                        set +x
                        set -eu

                        IMAGE_DIGEST=$(cat "$IMAGE_DIGEST_FILE")

                        export COSIGN_PASSWORD

                        cosign sign \
                            --key "$COSIGN_KEY" \
                            --yes "$IMAGE_DIGEST"
                    '''
                }
            }
        }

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

                        IMAGE_DIGEST=$(cat "$IMAGE_DIGEST_FILE")

                        cosign verify \
                            --key "$COSIGN_PUBLIC_KEY" \
                            "$IMAGE_DIGEST"
                    '''
                }
            }
        }

        stage('Kubernetes Manifest Validation') {
            steps {
                sh '''
                    set -eu

                    kubectl apply \
                        --dry-run=client \
                        -f k8s_deployment_service.yaml
                '''
            }
        }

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

                        IMAGE_DIGEST=$(cat "$IMAGE_DIGEST_FILE")

                        kubectl apply \
                            -f k8s_deployment_service.yaml

                        kubectl set image deployment/numeric-app \
                            devsecops-container="$IMAGE_DIGEST"

                        kubectl rollout status \
                            deployment/numeric-app \
                            --timeout=300s

                        kubectl get deployment numeric-app
                        kubectl get pods
                        kubectl get svc
                    '''
                }
            }
        }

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

                    mkdir -p "$REPORT_DIR"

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
        }

        stage('Falco Runtime Monitoring Check') {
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
                            kubectl get pods -n falco
                            kubectl get daemonset -n falco
                        else
                            echo "WARNING: Falco namespace not installed."
                            echo "Runtime monitoring is not yet available."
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
                artifacts: '''
                    security-reports/**,
                    target/site/jacoco/**,
                    .image-digest
                ''',
                fingerprint: true
            )
        }

        success {
            echo '''
            ==========================================
                 DEVSECOPS PIPELINE SUCCESSFUL
            ==========================================
            Gitleaks
            Trivy Filesystem
            Hadolint
            Maven Build and Tests
            JaCoCo
            SonarQube SAST
            SonarQube Quality Gate
            OWASP Dependency-Check
            Checkov
            Docker Build
            Trivy Image Scan
            Syft SBOM
            Docker Hub Push
            Cosign Signing
            Cosign Verification
            Kubernetes Deployment
            OWASP ZAP (when enabled)
            Falco Status Check
            ==========================================
            '''
        }

        failure {
            echo 'DEVSECOPS PIPELINE FAILED. Review failed stage and reports.'
        }

        cleanup {
            echo 'Pipeline execution completed.'
        }
    }
}

```

**Important implementation notes:**

1. The pipeline retains both Docker Hub tags, but deploys the immutable registry digest. This prevents the deployment from depending on the mutable `latest` tag.
2. The Cosign public key is a new Jenkins Secret file credential. Verification happens before Kubernetes deployment.
3. The Kubernetes dry run validates the manifest against the API client, but does not replace server-side admission-policy enforcement.
4. The Falco stage checks the DaemonSet's existence and status. It does not claim that Falco alert ingestion is configured.
5. The ZAP stage is opt-in. The application must be accessible from the Jenkins VM at the supplied staging URL.

The SonarQube quality gate uses the official Jenkins integration and requires the webhook ending in `/sonarqube-webhook/`.&#x20;

[image](https://www.google.com/s2/favicons?domain=https://www.jenkins.io\&sz=32)

Jenkins+1



## **5. Install security tools on your Azure Ubuntu VM**

Run these commands on the existing VM using an administrator account.

### **Step 1 – Install common dependencies**

```
sudo apt-get update

sudo apt-get install -y \
  curl wget gnupg tar unzip \
  python3 python3-venv python3-pip \
  jq git ca-certificates
```

### **Step 2 – Install Gitleaks**

```
GITLEAKS_VERSION=8.24.2

cd /tmp

wget -q \
"https://github.com/gitleaks/gitleaks/releases/download/v${GITLEAKS_VERSION}/gitleaks_${GITLEAKS_VERSION}_linux_x64.tar.gz"

tar -xzf gitleaks_${GITLEAKS_VERSION}_linux_x64.tar.gz

sudo install gitleaks /usr/local/bin/gitleaks

gitleaks version
```

### **Step 3 – Install Trivy**

Use the official Ubuntu repository.

```
sudo apt-get install -y wget gnupg

wget -qO - \
https://aquasecurity.github.io/trivy-repo/deb/public.key \
| gpg --dearmor \
| sudo tee /usr/share/keyrings/trivy.gpg > /dev/null

echo "deb [signed-by=/usr/share/keyrings/trivy.gpg] https://aquasecurity.github.io/trivy-repo/deb generic main" \
| sudo tee /etc/apt/sources.list.d/trivy.list

sudo apt-get update

sudo apt-get install -y trivy

trivy --version
```

[image](https://www.google.com/s2/favicons?domain=https://www.trivy.dev\&sz=32)

Trivy+1

### **Step 4 – Install Syft**

```
curl -sSfL \
https://raw.githubusercontent.com/anchore/syft/main/install.sh \
| sudo sh -s -- -b /usr/local/bin

syft version
```

### **Step 5 – Install Cosign**

```
COSIGN_VERSION=2.4.1

cd /tmp

wget -q \
"https://github.com/sigstore/cosign/releases/download/v${COSIGN_VERSION}/cosign-linux-amd64"

sudo install cosign-linux-amd64 /usr/local/bin/cosign

cosign version
```

### **Step 6 – Install Checkov**

Use an isolated Python virtual environment.

```
sudo python3 -m venv /opt/devsecops-tools

sudo /opt/devsecops-tools/bin/pip install --upgrade pip

sudo /opt/devsecops-tools/bin/pip install checkov

sudo ln -sf \
/opt/devsecops-tools/bin/checkov \
/usr/local/bin/checkov

checkov --version
```

### **Step 7 – Install Hadolint**

```
HADOLINT_VERSION=2.12.0

cd /tmp

wget -q \
"https://github.com/hadolint/hadolint/releases/download/v${HADOLINT_VERSION}/hadolint-Linux-x86_64"

sudo install hadolint-Linux-x86_64 /usr/local/bin/hadolint

hadolint --version
```

### **Step 8 – Install OWASP Dependency-Check**

Download the official CLI release from the OWASP Dependency-Check GitHub releases.

After downloading the Linux release ZIP:

```
sudo mkdir -p /opt/dependency-check

sudo unzip dependency-check-*-release.zip \
-d /opt/dependency-check

sudo find /opt/dependency-check \
-name dependency-check.sh
```

Create a command link using the actual extracted path:

```
sudo ln -sf \
/opt/dependency-check/dependency-check/bin/dependency-check.sh \
/usr/local/bin/dependency-check.sh
```

Verify:

```
dependency-check.sh --version
```

If the archive extracts into a differently named directory, adjust the link accordingly.

### **Step 9 – Configure SonarQube Community Build**

[docs.sonarsource.com](https://docs.sonarsource.com/sonarqube-server/2025.1/try-out-sonarqube?utm_source=chatgpt.com)

Use Docker on your existing Azure VM.

First, configure the required Linux kernel settings:

```
sudo sysctl -w vm.max_map_count=524288

sudo sysctl -w fs.file-max=131072
```

Persist them:

```
sudo tee /etc/sysctl.d/99-sonarqube.conf <<EOF
vm.max_map_count=524288
fs.file-max=131072
EOF

sudo sysctl --system
```

Create persistent volumes:

```
docker volume create sonarqube_data
docker volume create sonarqube_extensions
docker volume create sonarqube_logs
```

Start SonarQube:

```
docker run -d \
  --name sonarqube \
  --restart unless-stopped \
  -p 127.0.0.1:9000:9000 \
  -v sonarqube_data:/opt/sonarqube/data \
  -v sonarqube_extensions:/opt/sonarqube/extensions \
  -v sonarqube_logs:/opt/sonarqube/logs \
  sonarqube:community
```

Verify:

```
docker ps

docker logs -f sonarqube
```

Access it through an SSH tunnel:

```
ssh -L 9000:localhost:9000 \
  YOUR_VM_USER@YOUR_VM_IP
```

Then open:

```
http://localhost:9000
```

Create your SonarQube project:

```
Project Key: numeric
Project Name: Numeric Application
```

Generate an analysis token and save it in Jenkins as `sonarqube-token`.

**Jenkins configuration**

Navigate to:

`Manage Jenkins → System → SonarQube installations`

Configure:

| Setting              | Value                   |
| -------------------- | ----------------------- |
| Name                 | `sonarqube`             |
| Server URL           | `http://localhost:9000` |
| Authentication token | `sonarqube-token`       |

Configure the webhook in SonarQube:

```
http://YOUR_VM_PRIVATE_IP:8080/sonarqube-webhook/
```

Use the actual Jenkins address and port accessible from SonarQube. Ensure firewall rules allow this connection without exposing Jenkins or SonarQube unnecessarily.

The trailing slash in the webhook URL is mandatory.&#x20;

[image](https://www.google.com/s2/favicons?domain=https://www.jenkins.io\&sz=32)

Jenkins+1



### **Step 10 – OWASP ZAP**

ZAP runs through Docker, so you don't need another permanent service.

```
docker pull ghcr.io/zaproxy/zaproxy:stable
```

### **Step 11 – Generate Cosign keys**

```
sudo mkdir -p /root/cosign-keys

sudo chmod 700 /root/cosign-keys

cd /root/cosign-keys

sudo cosign generate-key-pair
```

Keep the generated files:

```
cosign.key
cosign.pub
```

Upload them to Jenkins as:

- `cosign.key` → `cosign-private-key`
- `cosign.pub` → `cosign-public-key`
- Key password → `cosign-key-password`

Never commit the private key to Git.

## **6. Install Falco on Kubernetes**

Falco should run on the Kubernetes worker nodes, not just on your Azure Jenkins VM.

[Falcoに入門する - TECHSTEP](https://images.openai.com/static-rsc-4/qik2_0af_pDj108f3Q0CtovUQMZAxWqRvtD7xOt9H2GfIEE1qmtkqvTpDQBFYa76VDwlV01wSW4NwVO3VjI0TVHSk8rL-oD1skbj38y7Kn2723Q8BF1SAhYJp_o2GUD0UJ0fQbe3X0tEXmnTF98r0nCw--QlL0H8TegQGsLu8r8?purpose=inline)

[techstep.hatenablog.com](https://techstep.hatenablog.com/entry/2020/12/28/104433?utm_source=chatgpt.com)

If Helm is already available:

```
helm repo add falcosecurity \
https://falcosecurity.github.io/charts

helm repo update
```

Install Falco:

```
helm install falco \
falcosecurity/falco \
--namespace falco \
--create-namespace
```

Check:

```
kubectl get pods -n falco

kubectl get daemonset -n falco
```

For production, verify that your cluster's kernel, container runtime and eBPF/driver configuration are supported. Also configure alert forwarding; simply installing the DaemonSet does not automatically create a centralized security dashboard.

## **7. Configure Jenkins plugins**

Go to `Manage Jenkins → Plugins → Available plugins`.

Verify these plugins are installed:

| Plugin                        | Purpose                     |
| ----------------------------- | --------------------------- |
| Pipeline                      | Jenkinsfile execution       |
| Git                           | Repository checkout         |
| Credentials Binding           | Secure credential injection |
| SonarQube Scanner for Jenkins | SonarQube integration       |
| JUnit                         | Test result publishing      |

Your existing SonarQube plugin should be sufficient if it provides `withSonarQubeEnv` and `waitForQualityGate`.

Do not change your existing JDK or Maven installations.

## **8. Maven POM configuration**

Keep your existing Spring Boot 3.5.16 and Java 21 configuration.

Check whether JaCoCo is already configured. If not, add this plugin inside the existing `plugins` section:

```
<plugin>
    <groupId>org.jacoco</groupId>
    <artifactId>jacoco-maven-plugin</artifactId>
    <version>0.8.13</version>

    <executions>
        <execution>
            <goals>
                <goal>prepare-agent</goal>
            </goals>
        </execution>

        <execution>
            <id>report</id>
            <phase>verify</phase>
            <goals>
                <goal>report</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

Run:

```
mvn clean verify

ls -l target/site/jacoco/
```

Expected output:

```
index.html
jacoco.xml
jacoco.csv
```

Do not add a second JaCoCo configuration if one already exists.

## **9. Jenkins permissions and verification**

Your Jenkins service account must be able to execute the installed tools.

Check:

```
sudo -u jenkins bash -c '
    java -version
    mvn -version
    docker --version
    gitleaks version
    trivy --version
    syft version
    cosign version
    checkov --version
    hadolint --version
    dependency-check.sh --version
'
```

If Jenkins cannot access Docker:

```
sudo usermod -aG docker jenkins

sudo systemctl restart jenkins
```

This requires a Jenkins restart, which interrupts active builds. Also remember that Docker group membership effectively grants root-equivalent host privileges. Keep access restricted.

**Small final Jenkinsfile adjustment:** Use a single-line artifact pattern in the `post` block:

```
archiveArtifacts(
    allowEmptyArchive: true,
    artifacts: 'security-reports/**,target/site/jacoco/**,.image-digest',
    fingerprint: true
)
```

For the Docker push stage, also use an EXIT trap immediately after logging in:

```
trap 'docker logout >/dev/null 2>&1 || true' EXIT
```

This ensures cleanup even when a push command fails.

## **10. Optional monitoring stack**

Prometheus and Grafana are also open-source. They can be installed on your existing Kubernetes cluster, but consider the cluster's available resources before enabling them.

[Fichier:Prometheus software logo.svg - Wikisource](https://images.openai.com/static-rsc-4/fepPjY_neWlerRDx3jGoMbIOODcqUKFP-xK4JCE9gDYjfgE0oZnQot03AShEimFI4xKFWOI5UkXjaTG5Dwy-Y6sHZ8WssrPUsV611AhkfF-bWCojn6LHVlZJ72EWwkfGYPP-yz9x7o0jRJ2iAd1ocItnGSxJJ8IUWLVCqGrrn3I?purpose=inline)

**Prometheus**

Metrics collection and monitoring

[Official website](https://prometheus.io/?utm_source=chatgpt.com)

[File:Grafana logo.svg - Wikimedia Commons](https://images.openai.com/static-rsc-4/wFlazXwUNtzBWhhYsfsO-iUHvVSX5psinU3cIyRBrPH-55jhN6vA1HJ-mF2Hp100x3Tof5pLNGXUx0-pTz7u8q_JpmVgKgCX44IZUc_4hgiVbRagjB30d5GhTLYc6_wu5rfBVxWTQQ0KKNKianfSW18M10GjLFTQJ_SxujesfgQ?purpose=inline)

**Grafana**

Monitoring dashboards and visualization

[Open-source edition](https://grafana.com/oss/grafana/?utm_source=chatgpt.com)

You can install the community Helm chart:

```
helm repo add prometheus-community \
https://prometheus-community.github.io/helm-charts

helm repo update

helm install monitoring \
prometheus-community/kube-prometheus-stack \
--namespace monitoring \
--create-namespace
```

This is optional and separate from the Jenkins pipeline.

## **11. Final validation checklist**

**Implementation progress**

## **0/16**

Existing jdk21 and maven3 tools verified

Docker Hub credentials retained

Kubeconfig credential retained

SonarQube Community Build running

SonarQube Jenkins webhook configured

NVD API key configured

Gitleaks installed

Trivy installed

Syft and Cosign installed

Checkov and Hadolint installed

OWASP Dependency-Check installed

Cosign public/private keys configured

JaCoCo XML report generated

Falco DaemonSet running

Jenkinsfile updated

First pipeline build successful

Reset checklist

## **12. Expected final result**

Your Jenkins build should produce these reports:

```
security-reports/
├── gitleaks.json
├── trivy-fs.json
├── trivy-image.json
├── checkov.json
├── sbom.cdx.json
├── sbom.spdx.json
├── dependency-check/
│   ├── dependency-check-report.html
│   └── dependency-check-report.json
└── zap-report.html
```

Your existing deployment remains:

| Component          | Preserved value               |
| ------------------ | ----------------------------- |
| Docker image       | `numeric`                     |
| Build tag          | `${BUILD_NUMBER}`             |
| Latest tag         | `latest`                      |
| Docker credentials | `dockerhub-creds`             |
| Kubeconfig         | `kubeconfig-devsecops`        |
| Deployment         | `numeric-app`                 |
| Container          | `devsecops-container`         |
| Manifest           | `k8s_deployment_service.yaml` |
| Java               | 21                            |
| Maven              | 3.8.7                         |

**My final recommendation:** Start with a non-production build and verify each security gate before enabling deployment. In particular, test Cosign signing and verification, SonarQube webhook connectivity, and the Kubernetes digest deployment before using the pipeline against a production cluster.

Useful official documentation:

- [Gitleaks](https://github.com/gitleaks/gitleaks?utm_source=chatgpt.com)
- [Trivy](https://trivy.dev/?utm_source=chatgpt.com)
- [Syft](https://github.com/anchore/syft?utm_source=chatgpt.com)
- [Cosign](https://docs.sigstore.dev/cosign/?utm_source=chatgpt.com)
- [Checkov](https://www.checkov.io/?utm_source=chatgpt.com)
- [Falco](https://falco.org/docs/?utm_source=chatgpt.com)
- [OWASP ZAP](https://www.zaproxy.org/docs/?utm_source=chatgpt.com)
# Trivy vs OWASP Dependency-Check


## 2. Feature Comparison

| Feature | Trivy | OWASP Dependency-Check |
|---|---|---|
| Java/Maven dependencies | Yes | Yes |
| OS package vulnerabilities | Yes | Limited |
| Docker image vulnerabilities | Yes | No |
| Filesystem scanning | Yes | Yes |
| Java dependency analysis | Identifies package vulnerabilities | Specialized dependency analysis |
| Dependency identification | Package and lockfile analysis | Dependency identification and CPE matching |
| SBOM generation | Yes | Not its primary purpose |
| License/security misconfiguration | Additional Trivy capabilities | Not its primary purpose |




## **Recommended Jenkins pipeline sequence**

1. **Checkout source code**

   Git checkout
2. **Secret and source scanning**

   Gitleaks · Trivy filesystem
3. **Build and quality checks**

   Maven · JaCoCo · SonarQube · Dependency-Check · PIT
4. **Build Docker image**

   Docker build with BUILD_NUMBER tag
5. **Trivy image scan**

   OS and application vulnerabilities
6. **Syft SBOM generation**

   Software Bill of Materials
7. **Cosign signing**

   Sign the image digest
8. **Checkov Kubernetes scan**

   Validate Deployment, Service and NetworkPolicy YAML
9. **Cosign verification**

   Verify the image signature
10. **Kubernetes validation and deployment**

