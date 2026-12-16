// Adapted from Search-iOS Sources/Shield.swift. Copyright (c) 2026 Office Commun. MIT license.
(function () {
  'use strict';
  var host = location.hostname.replace(/\.$/, '').toLowerCase();
  var selectors = [
    '.adsbygoogle', '[id^="google_ads_"]', '[id^="div-gpt-ad"]',
    '[id^="taboola-"]', '#taboola-below-article', 'iframe[src*="doubleclick.net"]',
    'iframe[src*="googlesyndication"]', 'iframe[src*="amazon-adsystem"]',
    '.ad-slot', '.ad-slot-container', '.top-banner-ad-container',
    '.ad-leaderboard', '.ad-billboard', '.ad-giga', '.ad-mpu', '.ad-mrec',
    '.ad-unit', '.adunit', '.adslot', '.dfp-ad', '.gpt-ad', '.w_ad'
  ];
  var matches = function (domain) {
    return host === domain || host.endsWith('.' + domain);
  };
  if (matches('as.com') || matches('elpais.com')) selectors.push('.ad');
  if (matches('theguardian.com')) selectors.push('.top-fronts-banner-ad-container');
  if (matches('independent.co.uk') || matches('the-independent.com')) selectors.push('#billboard-wrapper');
  if (matches('cnn.com')) selectors.push('.ad-slot-header__wrapper');
  if (matches('reddit.com')) {
    selectors.push('shreddit-ad-post', 'shreddit-comments-page-ad', 'shreddit-sidebar-ad',
      'shreddit-dynamic-ad-link', 'comment-tree-ad', '.promotedlink');
  }
  if (/^(www\.)?google\.[a-z.]+$/.test(host) && location.pathname === '/search') {
    selectors.push('#tads', '#tadsb', '#bottomads', '#atvcap', '[data-text-ad]',
      '.commercial-unit-mobile-top', '.commercial-unit-mobile-bottom');
  }
  var previous = document.getElementById('searchbridge-shield');
  if (previous) previous.remove();
  var sheet = document.createElement('style');
  sheet.id = 'searchbridge-shield';
  sheet.textContent = selectors.join(',') + ' { display: none !important; }';
  (document.head || document.documentElement).appendChild(sheet);
})();
