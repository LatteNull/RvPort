# 独立真实编译夹具；不得用于用户环境。配套 LLVM bundle 来自待验收后端镜像。
ARG BACKEND_IMAGE=rvport-backend:local
FROM ${BACKEND_IMAGE}
USER root
RUN apt-get update && apt-get install -y --no-install-recommends \
    gcc-12 g++-12 gcc-13 g++-13 python3-pytest python3-coverage python3-jsonschema python3-yaml \
    openssh-server cmake make bear && rm -rf /var/lib/apt/lists/*
ENTRYPOINT []
CMD ["python3", "-m", "pytest"]
