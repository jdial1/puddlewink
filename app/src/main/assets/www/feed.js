// Reads feeds that contain video files (video podcasts).
const get = async address => {
  const res = await fetch(`/feed?url=${encodeURIComponent(address)}`);
  if (!res.ok) throw new Error('The address did not open.');
  return res.text();
};
const child = (node, tag) => [...node.children].find(c => c.localName === tag);
const plain = html => new DOMParser().parseFromString(html, 'text/html').body.textContent.replace(/\s+/g, ' ').trim();

// Many old feeds still write http. The app always uses the https form of an address.
const secure = url => url.trim().replace(/^http:/, 'https:');

export function parseFeed(text, url) {
  const xml = new DOMParser().parseFromString(text, 'text/xml'), channel = xml.querySelector('channel');
  if (xml.querySelector('parsererror') || !channel) throw new Error('This address is not a feed.');
  const episodes = [...channel.querySelectorAll('item')].flatMap(item => {
    const file = [...item.children].find(c => c.localName === 'enclosure' && c.getAttribute('type')?.startsWith('video/'));
    const from = secure(file?.getAttribute('url') ?? '');
    if (!from.startsWith('https://')) return [];
    return [{
      title: child(item, 'title')?.textContent.trim() || 'Video', from,
      description: plain(child(item, 'summary')?.textContent || child(item, 'description')?.textContent || ''),
      date: Date.parse(child(item, 'pubDate')?.textContent) || 0, size: Number(file.getAttribute('length')) || 0,
    }];
  }).sort((a, b) => b.date - a.date);
  if (!episodes.length) throw new Error('This feed has no video files. It can be an audio podcast.');
  return { name: child(channel, 'title')?.textContent.trim() || 'Videos', url, episodes };
}

export const readFeed = async url => parseFeed(await get(url), url);

// The public podcast directory gives the current feed address that the publisher offers.
export async function feedOf(directoryId) {
  const [show] = JSON.parse(await get(`https://itunes.apple.com/lookup?id=${directoryId}`)).results;
  if (!show?.feedUrl) throw new Error('The directory does not list this show now.');
  return readFeed(secure(show.feedUrl));
}
