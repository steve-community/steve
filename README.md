![SteVe](src/main/webapp/static/images/logo.png) 

[![build and run tests](https://github.com/steve-community/steve/actions/workflows/main.yml/badge.svg)](https://github.com/steve-community/steve/actions/workflows/main.yml)

SteVe started its life at the RWTH Aachen University [in 2013](https://github.com/steve-community/steve/issues/827). 
The name is derived from _Steckdosenverwaltung_ in German (in English: socket administration). 
The aim of SteVe is to support the deployment and popularity of electric mobility, so it is easy to install and to use. 
It provides basic functions for the administration of charge points, user data, and RFID cards for user authentication and was tested successfully in operation.

SteVe is considered as an open platform to implement, test and evaluate novel ideas for electric mobility, like authentication protocols, reservation mechanisms for charge points, and business models for electric mobility. 
The project is distributed under [GPL](LICENSE.txt) and is free to use. 
If you are going to deploy it we are happy to see the [logo](website/logo/managed-by-steve.pdf) on a charge point.

# Relation to Powerfill

[Powerfill](https://powerfill.io/) is a SaaS company to expand beyond the basics of SteVe. 
While SteVe covers the basics of OCPP functionality in a DIY sense, Powerfill offers more and enterprise features with ease of use. 
Read more in [the company announcement](https://github.com/steve-community/steve/issues/1643) and [the public launch post](https://powerfill.io/blog/from-university-project-to-enterprise-platform).

> [!IMPORTANT]
> ⚡ **OCPP 1.6 certification for Powerfill** 🎉
>
> Powerfill's OCPP backend has received [Open Charge Alliance (OCA) certification](https://openchargealliance.org/participants/powerfill-technologies-ltd/) for _OCPP 1.6 Core + C (Smart Charging) + S (Advanced Security)_.
> Powerfill incorporates SteVe's OCPP protocol implementation without modifying its logic or behavior.
> SteVe's OCPP implementation has therefore been independently validated through its integration into the certified Powerfill backend.
> The certificate formally applies only to the certified Powerfill backend and version, not to SteVe as a standalone, open-source distribution or to other SteVe builds and deployments.

# Charge Point Support

Electric charge points using the following OCPP versions are supported:

* OCPP1.2S
* OCPP1.2J
* OCPP1.5S
* OCPP1.5J
* OCPP1.6S
* OCPP1.6J (incl. [Security Extensions](https://github.com/steve-community/steve/wiki/OCPP-1.6J-Security-Configuration))

For Charging Station compatibility please check:
https://github.com/steve-community/steve/wiki/Charging-Station-Compatibility

## OCPP 1.6J message ordering

A sender should wait for a matching `CALLRESULT`, `CALLERROR`, or timeout before sending its next
`CALL` to the same peer. Each direction is independent, so a station and SteVe can each have a
`CALL` in flight at the same time.

SteVe processes inbound messages, outbound replies, and outbound calls through separate asynchronous
[channels](src/main/java/de/rwth/idsg/steve/config/MessagingConfiguration.java).
The [WebSocket session decorator](src/main/java/de/rwth/idsg/steve/ocpp/ws/ConcurrentWebSocketHandler.java)
serializes transport writes on a session. SteVe does not currently wait for the response to one outbound
`CALL` before sending another to the same station, and it accepts overlapping inbound calls.

The [outbound pipeline](src/main/java/de/rwth/idsg/steve/ocpp/ws/pipeline/OutgoingPipeline.java) registers
the response context before sending a `CALL` and removes it if sending fails. The
[deserializer](src/main/java/de/rwth/idsg/steve/ocpp/ws/pipeline/Deserializer.java) matches replies by
WebSocket session ID and OCPP message ID, and checks the response timeout against the frame's arrival time.

If outbound ordering is implemented, the per-station queue should release the next call after a matching
reply or timeout, and recover when sending fails or the session disconnects. Replies to station-initiated
calls must be able to proceed while an outbound call is pending. See [#2126](https://github.com/steve-community/steve/issues/2126).

# System Requirements

SteVe requires 
* JDK 25 or newer
* Maven 
* MySQL or MariaDB. You should use [one of these](.github/workflows/main.yml#L11-L35) supported versions.

to build and run. 

SteVe is designed to run standalone, a java servlet container / web server (e.g. Apache Tomcat), is **not** required.

# Configuration and Installation

1. Database preparation:

    **Important**: Make sure that the time zone of the MySQL server is the same as [the time zone of SteVe](src/main/java/de/rwth/idsg/steve/SteveConfiguration.java#L46). Since `UTC` is strongly recommended by OCPP, it is the default in SteVe and you should set it in MySQL, accordingly.

    Make sure MySQL is reachable via TCP (e.g., remove `skip-networking` from `my.cnf`).
    The following MySQL statements can be used as database initialization (adjust database name and credentials according to your setup).

    ```
    CREATE DATABASE stevedb CHARACTER SET utf8 COLLATE utf8_unicode_ci;
    CREATE USER 'steve'@'localhost' IDENTIFIED BY 'changeme';
    GRANT ALL PRIVILEGES ON stevedb.* TO 'steve'@'localhost';
    ```
        
2. Download and extract tarball:

    You can download and extract the SteVe releases using the following commands (replace X.X.X with the desired version number):
    ```
    wget https://github.com/steve-community/steve/archive/steve-X.X.X.tar.gz
    tar xzvf steve-X.X.X.tar.gz
    cd steve-X.X.X
    ```

3. Configure SteVe **before** building:

    The basic configuration is defined in [application-prod.properties](src/main/resources/application-prod.properties):
      - You _must_ change [database configuration](src/main/resources/application-prod.properties#L7-L13)
      - You _must_ change [the host](src/main/resources/application-prod.properties#L28) to the correct IP address of your server
      - You _must_ change [web interface credentials](src/main/resources/application-prod.properties#L15-L18)
      - You _can_ access the application via HTTPS, by [enabling it and setting the keystore properties](src/main/resources/application-prod.properties#L36-L41)

    For advanced configuration please see the [Configuration wiki](https://github.com/steve-community/steve/wiki/Configuration)

4. Build SteVe:

    To compile SteVe simply use Maven. A runnable `war` file containing the application and configuration will be created in the subdirectory `steve/target`.

    ```
    # ./mvnw package -Pprod,mysql
    ```

    To build against MariaDB instead, use:

    ```
    # ./mvnw package -Pprod,mariadb
    ```

5. Run SteVe:

    To start the application run (please do not run SteVe as root):

    ```
    # java -jar target/steve.war
    ```

6. After SteVe has successfully started, you can access the web interface using the configured credentials under:
    
    ```
    http://<your-server-ip>:<port>/steve/manager
    ```

7. Add a charge point:
   1. In order for SteVe to accept messages from a charge point, the charge point must first be registered. To add a charge point to SteVe select *Data Management* >> *Charge Points* >> *Add*. Enter the ChargeBox ID configured in the charge point and confirm.

   2. The charge points must be configured to communicate with following addresses. Depending on the OCPP version of the charge point, SteVe will automatically route messages to the version-specific implementation.
      - SOAP: `http://<your-server-ip>:<port>/steve/services/CentralSystemService`
      - WebSocket/JSON: `ws://<your-server-ip>:<port>/steve/websocket/CentralSystemService`

As soon as a heartbeat is received, you should see the status of the charge point in the SteVe Dashboard.

*Have fun!*

# Infrastructure & Deployment

- **Docker**

  If you prefer to build and start this project via docker (you can skip the steps 1, 4 and 5 from above), this can be done as follows: `docker compose up -d`

  Because the docker compose file is written to build the project for you, you still have to change the project configuration settings from step 3.
  Instead of changing the [application-prod.properties](src/main/resources/application-prod.properties), you have to change the [application-docker.properties](src/main/resources/application-docker.properties). There you have to change all configurations which are described in step 3.
  The database password for the user "steve" has to be the same as you have configured it in the docker compose file.

  With the default docker compose configuration, the web interface will be accessible at: `http://localhost:8180`

- **Kubernetes**

  First build your image, and push it to a registry your K8S cluster can access. Make sure the build args in the docker build command are set with the same database configuration that the main deployment will use.

  `docker build --build-arg DB_HOST= --build-arg DB_PORT= --build-arg DB_USERNAME= --build-arg DB_PASSWORD= --build-arg DB_DATABASE=  -f k8s/docker/Dockerfile -t <IMAGE_NAME> .`

  `docker push <IMAGE_NAME>`

  Then go to `k8s/yaml/Deployment.yaml` and change `### YOUR BUILT IMAGE HERE ###` to your image tag, and fill in the environment variables with the same database connection that you used at build time.

  After this, create the namespace using `kubectl create ns steve` and apply your yaml with `kubectl apply -f k8s/yaml/Deployment.yaml` followed by `kubectl apply -f k8s/yaml/Service.yaml`

  To access this publicly, you'll also have to setup an ingress using something like nginx or traefik.

- **Ubuntu** — [Prepare an Ubuntu VM for SteVe](https://github.com/steve-community/steve/wiki/Prepare-Ubuntu-VM-for-SteVe)

- **AWS** — [Create a SteVe instance using Lightsail](https://github.com/steve-community/steve/wiki/Create-SteVe-Instance-in-AWS-Lightsail)

# Screenshots

1. [Home](website/screenshots/home.png)
1. [Connector Status](website/screenshots/connector-status.png)
1. [Data Management - Charge Points](website/screenshots/chargepoints.png)
1. [Data Management - OCPP Tags](website/screenshots/ocpp-tags.png)
1. [Data Management - Users](website/screenshots/users.png)
1. [Data Management - Charging Profiles](website/screenshots/charging-profiles.png)
1. [Data Management - Reservations](website/screenshots/reservations.png)
1. [Data Management - Transactions](website/screenshots/transactions.png)
1. [Events and Certificates - Security Events](website/screenshots/events-security.png)
1. [Events and Certificates - Status Events](website/screenshots/events-status.png)
1. [Events and Certificates - Installed Certificates](website/screenshots/certiticates-installed.png)
1. [Events and Certificates - Signed Certificates](website/screenshots/certiticates-signed.png)
1. [Operations - OCPP v1.2](website/screenshots/ocpp12.png)
1. [Operations - OCPP v1.5](website/screenshots/ocpp15.png)
1. [Operations - OCPP v1.6](website/screenshots/ocpp16.png)
1. [Settings](website/screenshots/settings.png)
1. [APIs](website/screenshots/apis.png)

# OpenAPI spec

An export of the actual OpenAPI spec for APIs is available [here](api-docs.json).
To explore it interactively, open it in the [Live Swagger Editor](https://editor.swagger.io/?url=https://raw.githubusercontent.com/steve-community/steve/refs/heads/master/api-docs.json).

# GDPR

If you are in the EU and offer vehicle charging to other people using SteVe, keep in mind that you have to comply to the General Data Protection Regulation (GDPR) as SteVe processes charging transactions, which can be considered personal data.

# Are you having issues?

See the [FAQ](https://github.com/steve-community/steve/wiki/FAQ)

# Acknowledgments

[goekay](https://github.com/goekay) thanks to
- [JetBrains](https://jb.gg/OpenSourceSupport) who support this project by providing a free All Products Pack license, and
- ej-technologies GmbH who support this project by providing a free license for their [Java profiler](https://www.ej-technologies.com/products/jprofiler/overview.html).
