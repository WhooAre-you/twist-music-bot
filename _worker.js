export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);

    if (url.pathname === "/my-ip") {
      const res = await fetch("https://ipapi.co/json/");
      return res;
    }

    const targetUrl = new URL("https://api.twistmena.com/music" + url.pathname + url.search);

    const headers = new Headers();
    for (const [key, value] of request.headers.entries()) {
      const lower = key.toLowerCase();
      if (
        lower.startsWith("cf-") ||
        lower.startsWith("x-forwarded") ||
        lower === "x-real-ip" ||
        lower === "host"
      ) {
        continue;
      }
      headers.set(key, value);
    }

    const init = {
      method: request.method,
      headers: headers,
      redirect: "follow"
    };

    if (request.method !== "GET" && request.method !== "HEAD") {
      init.body = request.body;
    }

    return await fetch(targetUrl.toString(), init);
  }
};
