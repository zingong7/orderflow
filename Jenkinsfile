pipeline {
    agent any

    options {
        timestamps()
        timeout(time: 40, unit: 'MINUTES')
        buildDiscarder(logRotator(numToKeepStr: '20'))
        disableConcurrentBuilds()
    }

    environment {
        REGISTRY = "${env.DOCKER_REGISTRY ?: 'localhost:5000'}"
        IMAGE_TAG = "${env.GIT_COMMIT ? env.GIT_COMMIT.take(8) : env.BUILD_NUMBER}"
        MAVEN_OPTS = '-Dmaven.repo.local=.m2 -Dorg.slf4j.simpleLogger.showDateTime=true'
        // Testcontainers talks to the daemon mounted into the agent.
        TESTCONTAINERS_RYUK_DISABLED = 'false'
    }

    stages {
        stage('Build') {
            steps {
                sh 'mvn -B clean compile'
            }
        }

        stage('Unit tests') {
            steps {
                sh 'mvn -B test'
            }
            post {
                always {
                    junit testResults: '**/target/surefire-reports/TEST-*.xml', allowEmptyResults: true
                }
            }
        }

        stage('Integration tests') {
            steps {
                // Spins real Postgres, Kafka and Redis via Testcontainers, then
                // runs the JaCoCo gate over unit + integration coverage combined.
                sh 'mvn -B verify'
            }
            post {
                always {
                    junit testResults: '**/target/failsafe-reports/TEST-*.xml', allowEmptyResults: true
                }
            }
        }

        stage('Coverage report') {
            steps {
                publishHTML(target: [
                    reportDir  : 'order-service/target/site/jacoco',
                    reportFiles: 'index.html',
                    reportName : 'Coverage - order-service',
                    keepAll    : true,
                    alwaysLinkToLastBuild: true,
                    allowMissing: true
                ])
                publishHTML(target: [
                    reportDir  : 'inventory-service/target/site/jacoco',
                    reportFiles: 'index.html',
                    reportName : 'Coverage - inventory-service',
                    keepAll    : true,
                    alwaysLinkToLastBuild: true,
                    allowMissing: true
                ])
            }
        }

        stage('Docker images') {
            steps {
                script {
                    ['order-service', 'inventory-service'].each { svc ->
                        sh """
                            docker build \
                              -f ${svc}/Dockerfile \
                              -t ${REGISTRY}/orderflow/${svc}:${IMAGE_TAG} \
                              -t ${REGISTRY}/orderflow/${svc}:latest \
                              .
                        """
                    }
                }
            }
        }

        stage('Push') {
            when {
                branch 'main'
            }
            steps {
                withCredentials([usernamePassword(
                        credentialsId: 'docker-registry',
                        usernameVariable: 'REG_USER',
                        passwordVariable: 'REG_PASS')]) {
                    sh 'echo "$REG_PASS" | docker login $REGISTRY -u "$REG_USER" --password-stdin'
                    script {
                        ['order-service', 'inventory-service'].each { svc ->
                            sh "docker push ${REGISTRY}/orderflow/${svc}:${IMAGE_TAG}"
                            sh "docker push ${REGISTRY}/orderflow/${svc}:latest"
                        }
                    }
                }
            }
            post {
                always {
                    sh 'docker logout $REGISTRY || true'
                }
            }
        }
    }

    post {
        always {
            archiveArtifacts artifacts: '**/target/*.jar', fingerprint: true, allowEmptyArchive: true
        }
        cleanup {
            cleanWs()
        }
    }
}
