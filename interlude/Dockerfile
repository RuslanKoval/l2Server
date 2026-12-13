FROM eclipse-temurin:27-jdk AS builder
RUN apt-get update && apt-get install -y --no-install-recommends ant && rm -rf /var/lib/apt/lists/*
WORKDIR /workspace/L2J_Mobius_CT_0_Interlude
COPY server/L2J_Mobius_CT_0_Interlude/build.xml ./build.xml
COPY server/L2J_Mobius_CT_0_Interlude/dist/libs ./dist/libs
COPY server/L2J_Mobius_CT_0_Interlude/java ./java
RUN ant jar

FROM eclipse-temurin:27-jdk
WORKDIR /opt/l2
COPY server/L2J_Mobius_CT_0_Interlude/dist/libs /opt/l2/libs
RUN rm -f /opt/l2/libs/*-sources.jar
COPY --from=builder /workspace/build/dist/libs/LoginServer.jar /opt/l2/libs/LoginServer.jar
COPY --from=builder /workspace/build/dist/libs/GameServer.jar /opt/l2/libs/GameServer.jar
COPY server/L2J_Mobius_CT_0_Interlude/dist/login /opt/l2/login
COPY server/L2J_Mobius_CT_0_Interlude/dist/game /opt/l2/game
RUN mkdir -p /opt/l2/login/log /opt/l2/game/log
