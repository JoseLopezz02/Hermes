FROM node:24-alpine
USER node
WORKDIR /home/node/app

# The packages have their own layer: they are installed again only when one of these two files changes.
COPY --chown=node package.json package-lock.json ./
RUN npm ci
COPY --chown=node . .
CMD ["npm", "run", "dev", "--", "--host"]
