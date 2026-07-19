def call(Map config = [:]) {

    pipeline {

        agent any

        tools {
            maven 'maven-tag'
            jdk 'JDK17-ITI'
        }

        environment {

            IMAGE_NAME = config.imageName
            IMAGE_TAG  = config.imageTag ?: env.BUILD_NUMBER

            PORT = config.port

            AWS_REGION = config.region ?: 'us-east-1'
            ACCOUNT_ID = config.accountId
            ECR_REPO   = config.ecrRepo
        }

        stages {

            stage('Change Config') {
                steps {
                    sh """
                    if [ -f src/main/resources/application.properties ]; then
                        sed -i 's/server.port=.*/server.port=${PORT}/' src/main/resources/application.properties
                    fi
                    """
                }
            }

            stage('Compile') {
                steps {
                    sh 'mvn clean compile'
                }
            }

            stage('Test') {
                steps {
                    sh 'mvn test'
                }
            }

            stage('Package') {
                steps {
                    sh 'mvn package -DskipTests'
                }
            }

            stage('Build Docker Image') {
                steps {
                    sh """
                    docker build \
                    -t ${IMAGE_NAME}:${IMAGE_TAG} .
                    """
                }
            }

            stage('Login to AWS ECR') {
                steps {

                    withCredentials([
                        [
                            $class: 'AmazonWebServicesCredentialsBinding',
                            credentialsId: 'aws-creds'
                        ]
                    ]) {

                        sh """
                        aws ecr get-login-password --region ${AWS_REGION} \
                        | docker login \
                        --username AWS \
                        --password-stdin \
                        ${ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com
                        """
                    }

                }
            }

            stage('Tag Docker Image') {
                steps {

                    sh """
                    docker tag \
                    ${IMAGE_NAME}:${IMAGE_TAG} \
                    ${ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com/${ECR_REPO}:${IMAGE_TAG}
                    """

                }
            }

            stage('Push Docker Image') {
                steps {

                    sh """
                    docker push \
                    ${ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com/${ECR_REPO}:${IMAGE_TAG}
                    """

                }
            }

            stage('Pull Latest Image') {
                steps {

                    sh """
                    docker pull \
                    ${ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com/${ECR_REPO}:${IMAGE_TAG}
                    """

                }
            }

            stage('Deploy') {
                steps {

                    sh """
                    docker stop ${IMAGE_NAME} || true

                    docker rm ${IMAGE_NAME} || true

                    docker run -d \
                        --restart unless-stopped \
                        --name ${IMAGE_NAME} \
                        -p ${PORT}:8080 \
                        ${ACCOUNT_ID}.dkr.ecr.${AWS_REGION}.amazonaws.com/${ECR_REPO}:${IMAGE_TAG}
                    """

                }
            }

            stage('Cleanup') {
                steps {
                    sh '''
                    docker image prune -f
                    '''
                }
            }

        }

        post {

            success {
                echo "Pipeline completed successfully."
            }

            failure {
                echo "Pipeline failed."
            }

            always {
                cleanWs()
            }

        }

    }

}
