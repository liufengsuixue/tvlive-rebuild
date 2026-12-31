package com.tvlive.rebuild;

import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private ChannelStore channelStore;
    private List<Channel> allChannels = new ArrayList<>();
    private List<Channel> visibleChannels = new ArrayList<>();
    private Set<String> favorites;

    private ListView channelList;
    private PlayerView playerView;
    private ExoPlayer player;
    private TextView statusText;
    private Button showAllButton;
    private Button showFavoritesButton;
    private Button updateButton;
    private Button previousButton;
    private Button favoriteButton;
    private Button nextButton;
    private ChannelAdapter adapter;

    private Channel currentChannel;
    private int currentSourceIndex;
    private boolean showingFavorites;
    private boolean updating;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_main);

        channelStore = new ChannelStore(this);
        favorites = channelStore.getFavorites();
        allChannels = channelStore.loadChannels();
        visibleChannels = new ArrayList<>(allChannels);

        channelList = findViewById(R.id.channelList);
        playerView = findViewById(R.id.playerView);
        statusText = findViewById(R.id.statusText);
        showAllButton = findViewById(R.id.showAllButton);
        showFavoritesButton = findViewById(R.id.showFavoritesButton);
        updateButton = findViewById(R.id.updateButton);
        previousButton = findViewById(R.id.previousButton);
        favoriteButton = findViewById(R.id.favoriteButton);
        nextButton = findViewById(R.id.nextButton);

        adapter = new ChannelAdapter();
        channelList.setAdapter(adapter);
        channelList.setOnItemClickListener((parent, view, position, id) -> playChannel(visibleChannels.get(position)));
        channelList.setOnItemLongClickListener((parent, view, position, id) -> {
            toggleFavorite(visibleChannels.get(position));
            return true;
        });

        player = new ExoPlayer.Builder(this).build();
        playerView.setPlayer(player);
        player.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (playbackState == Player.STATE_READY) {
                    statusText.setVisibility(View.GONE);
                } else if (playbackState == Player.STATE_BUFFERING) {
                    setStatus("正在缓冲…", false);
                } else if (playbackState == Player.STATE_ENDED && currentChannel != null) {
                    setStatus("直播流已断开，正在重连…", false);
                    playerView.postDelayed(MainActivity.this::playCurrentSource, 1500);
                }
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                tryNextSource();
            }
        });

        showAllButton.setOnClickListener(view -> showFavorites(false));
        showFavoritesButton.setOnClickListener(view -> showFavorites(true));
        updateButton.setOnClickListener(view -> updateSources());
        previousButton.setOnClickListener(view -> switchChannel(-1));
        favoriteButton.setOnClickListener(view -> {
            if (currentChannel != null) {
                toggleFavorite(currentChannel);
            }
        });
        nextButton.setOnClickListener(view -> switchChannel(1));

        if (!allChannels.isEmpty()) {
            playChannel(allChannels.get(0));
        } else {
            setStatus("没有找到频道，请点击更新源", true);
        }
    }

    private void showFavorites(boolean onlyFavorites) {
        showingFavorites = onlyFavorites;
        visibleChannels = new ArrayList<>();
        for (Channel channel : allChannels) {
            if (!onlyFavorites || favorites.contains(channel.getId())) {
                visibleChannels.add(channel);
            }
        }
        adapter.notifyDataSetChanged();
        if (visibleChannels.isEmpty()) {
            setStatus("还没有收藏频道", true);
        }
    }

    private void updateSources() {
        if (updating) {
            return;
        }
        updating = true;
        updateButton.setEnabled(false);
        setStatus("正在更新频道源…", false);
        new Thread(() -> {
            boolean success = false;
            try {
                success = channelStore.updateFromRemote();
            } catch (Exception exception) {
                success = false;
            }
            final boolean updated = success;
            runOnUiThread(() -> {
                updating = false;
                updateButton.setEnabled(true);
                if (updated) {
                    allChannels = channelStore.loadChannels();
                    favorites = channelStore.getFavorites();
                    showFavorites(showingFavorites);
                    setStatus("频道源更新成功", false);
                } else {
                    setStatus("更新失败，继续使用内置或缓存源", true);
                }
            });
        }, "channel-updater").start();
    }

    private void playChannel(Channel channel) {
        currentChannel = channel;
        currentSourceIndex = 0;
        int position = visibleChannels.indexOf(channel);
        if (position >= 0) {
            channelList.setItemChecked(position, true);
            channelList.setSelection(position);
        }
        String sourceDescription = channel.getCategory() + " · " + channel.getUrls().size() + " 个源";
        setStatus(channel.getName() + "  " + sourceDescription, false);
        playCurrentSource();
    }

    private void playCurrentSource() {
        if (currentChannel == null) {
            return;
        }
        if (currentChannel.getUrls().isEmpty()) {
            setStatus(currentChannel.getName() + "  暂未找到可用源", true);
            return;
        }
        if (currentSourceIndex >= currentChannel.getUrls().size()) {
            return;
        }
        String url = currentChannel.getUrls().get(currentSourceIndex);
        player.stop();
        player.clearMediaItems();
        player.setMediaItem(MediaItem.fromUri(Uri.parse(url)));
        player.prepare();
        player.play();
    }

    private boolean tryNextSource() {
        if (currentChannel != null && currentSourceIndex + 1 < currentChannel.getUrls().size()) {
            currentSourceIndex++;
            setStatus(currentChannel.getName() + "  正在切换备用源 " + (currentSourceIndex + 1), true);
            playCurrentSource();
            return true;
        }
        if (currentChannel != null) {
            setStatus(currentChannel.getName() + "  所有源暂不可用", true);
        }
        return true;
    }

    private void switchChannel(int offset) {
        if (visibleChannels.isEmpty()) {
            return;
        }
        int index = currentChannel == null ? 0 : visibleChannels.indexOf(currentChannel);
        if (index < 0) {
            index = 0;
        } else {
            index = (index + offset + visibleChannels.size()) % visibleChannels.size();
        }
        playChannel(visibleChannels.get(index));
    }

    private void toggleFavorite(Channel channel) {
        channelStore.toggleFavorite(channel.getId());
        favorites = channelStore.getFavorites();
        adapter.notifyDataSetChanged();
        if (showingFavorites) {
            showFavorites(true);
        }
        setStatus(favorites.contains(channel.getId()) ? "已收藏 " + channel.getName() : "已取消收藏 " + channel.getName(), false);
    }

    private void setStatus(CharSequence text, boolean error) {
        statusText.setText(text);
        statusText.setTextColor(error ? Color.parseColor("#FF8A8A") : Color.WHITE);
        statusText.setVisibility(View.VISIBLE);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_CHANNEL_UP) {
            switchChannel(-1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) {
            switchChannel(1);
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
            if (player.isPlaying()) {
                player.pause();
            } else {
                player.play();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    protected void onDestroy() {
        if (player != null) {
            player.release();
        }
        super.onDestroy();
    }

    private class ChannelAdapter extends BaseAdapter {
        @Override
        public int getCount() {
            return visibleChannels.size();
        }

        @Override
        public Object getItem(int position) {
            return visibleChannels.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = getLayoutInflater().inflate(R.layout.channel_item, parent, false);
                holder = new ViewHolder();
                holder.number = convertView.findViewById(R.id.channelNumber);
                holder.name = convertView.findViewById(R.id.channelName);
                holder.meta = convertView.findViewById(R.id.channelMeta);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }

            Channel channel = visibleChannels.get(position);
            int channelNumber = allChannels.indexOf(channel) + 1;
            holder.number.setText(String.valueOf(channelNumber));
            holder.name.setText(channel.getName());
            String favoriteMark = favorites.contains(channel.getId()) ? "  ★" : "";
            holder.meta.setText(channel.getCategory() + " · " + channel.getUrls().size() + " 个源" + favoriteMark);
            boolean selected = channel.equals(currentChannel);
            convertView.setBackgroundColor(selected ? Color.parseColor("#244A73") : Color.TRANSPARENT);
            return convertView;
        }
    }

    private static class ViewHolder {
        TextView number;
        TextView name;
        TextView meta;
    }
}
