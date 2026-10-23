export default {
  async fetch(request, env, ctx) {
    const targetBase = "https://api.twistmena.com/music";
    const url = new URL(request.url);
    const targetUrl = targetBase + url.pathname + url.search;

    const newHeaders = new Headers(request.headers);
    newHeaders.set("Host", "api.twistmena.com");

    const init = {
      method: request.method,
      headers: newHeaders,
      redirect: "follow"
    };

    // GET and HEAD requests cannot carry a body in standard Fetch API
    if (request.method !== "GET" && request.method !== "HEAD") {
      init.body = request.body;
    }

    const newRequest = new Request(targetUrl, init);
    return await fetch(newRequest);
  }
};
