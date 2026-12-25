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

export const readFeed = async url => url.startsWith('https://content.services.pbskids.org/')
  ? pbsShow(await get(url), url)
  : parseFeed(await get(url), url);

// The public podcast directory gives the current feed address that the publisher offers.
export async function feedOf(directoryId) {
  const [show] = JSON.parse(await get(`https://itunes.apple.com/lookup?id=${directoryId}`)).results;
  if (!show?.feedUrl) throw new Error('The directory does not list this show now.');
  return readFeed(secure(show.feedUrl));
}

// The PBS KIDS home page lists the shows in three tiers. Each show gets one entry, sorted by name.
export async function pbsShows() {
  const home = JSON.parse(await get('https://content.services.pbskids.org/v2/kidspbsorg/home/'));
  const seen = new Set();
  const shows = ['kids-programs-tier-1', 'kids-programs-tier-2', 'kids-programs-tier-3', 'kids-show-spotlight']
    .flatMap(tier => home.collections[tier]?.content ?? [])
    .filter(({ URI }) => URI.includes('/programs/'))
    .map(({ title, URI }) => ({ name: title, url: secure(URI).replace('content.services.pbs.org', 'content.services.pbskids.org') }))
    .filter(({ url }) => !seen.has(url) && seen.add(url))
    .sort((a, b) => a.name.localeCompare(b.name));
  return shows;
}

// A PBS KIDS show page is JSON, not XML. Only videos that have an mp4 file can be saved.
function pbsShow(text, url) {
  const json = JSON.parse(text);
  const episodes = ['episodes', 'clips'].flatMap(kind =>
    (json.collections?.[kind]?.content ?? [])
      .filter(video => video.mp4)
      .map(video => ({
        title: video.title || 'Video', from: secure(video.mp4),
        description: video.description ?? '', date: Date.parse(video.encore_date) || 0, size: 0,
        kind: kind === 'episodes' ? 'episode' : 'clip', seconds: video.duration ?? 0, expires: Date.parse(video.expire_date) || 0,
      }))).sort((a, b) => b.date - a.date);
  if (!episodes.length) throw new Error('This show has no files to save. Watch it in the PBS KIDS Video app.');
  return { name: json.object?.title || 'Videos', url, episodes };
}
