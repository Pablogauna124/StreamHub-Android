package com.stream.hub.catalog;

import android.content.Context;
import java.util.List;

public final class LocalJsonChannelProvider implements ChannelProvider {

    @Override
    public List<Channel> load(Context context) throws Exception {
        return CatalogLoader.load(context);
    }
}
