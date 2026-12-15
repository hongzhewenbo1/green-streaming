# syntax=docker/dockerfile:1

FROM nginx:latest

COPY nginx/conf.d/default.conf /etc/nginx/conf.d/default.conf

COPY www/dash /usr/share/nginx/html/dash

EXPOSE 80
