FROM python:3.12-slim
# Overridable, to build behind a network that blocks the default Python package index
ARG PIP_INDEX_URL=https://pypi.org/simple
ENV PIP_ROOT_USER_ACTION=ignore PIP_DISABLE_PIP_VERSION_CHECK=1
RUN pip install --no-cache-dir 'a2a-sdk[http-server]==1.4.0' uvicorn
