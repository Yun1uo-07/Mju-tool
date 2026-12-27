FROM postgres:16-alpine

COPY pgvector-0.8.0.tar.gz /tmp/pgvector.tar.gz

RUN sed -i "s/dl-cdn.alpinelinux.org/mirrors.aliyun.com/g" /etc/apk/repositories \
    && apk add --no-cache --virtual .build-deps build-base \
    && mkdir -p /tmp/pgvector \
    && tar -xzf /tmp/pgvector.tar.gz -C /tmp/pgvector --strip-components=1 \
    && cd /tmp/pgvector \
    && make OPTFLAGS="" with_llvm=no \
    && make install with_llvm=no \
    && cd / \
    && rm -rf /tmp/pgvector /tmp/pgvector.tar.gz \
    && apk del .build-deps
